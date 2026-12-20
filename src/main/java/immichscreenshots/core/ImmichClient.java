package immichscreenshots.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpRetryException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/** The few Immich API calls the mod needs. Works with Immich 2, 3 and 4. Use from one thread at a time. */
public class ImmichClient {

    public static final String[] PERMISSIONS = { "asset.upload", "album.read", "album.create", "albumAsset.create" };

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 60_000;

    private final Settings settings;
    private String albumId;
    /** Filled in by {@link #checkLink()}. */
    private JsonObject linkAlbum;
    private int linkServerMajor;

    public ImmichClient(Settings settings) {
        this.settings = settings;
    }

    public static final class ServerInfo {

        public final String version;
        public final List<String> missingPermissions;
        /** Album behind the shared link, or null when an API key is used. */
        public final String linkAlbum;

        ServerInfo(String version, List<String> missingPermissions, String linkAlbum) {
            this.version = version;
            this.missingPermissions = missingPermissions;
            this.linkAlbum = linkAlbum;
        }
    }

    public static final class Existing {

        public final String assetId;
        public final boolean trashed;

        Existing(String assetId, boolean trashed) {
            this.assetId = assetId;
            this.trashed = trashed;
        }
    }

    /** Checks the address and the API key or shared link without changing anything on the server. */
    public ServerInfo test() throws IOException {
        JsonObject numbers = object(call("GET", "/server/version", null));
        String version = text(numbers, "major") + "." + text(numbers, "minor") + "." + text(numbers, "patch");
        if (settings.isLink()) {
            checkLink();
            return new ServerInfo(version, Collections.emptyList(), text(linkAlbum, "albumName"));
        }
        Set<String> granted = new HashSet<>();
        for (JsonElement permission : array(object(call("GET", "/api-keys/me", null)).get("permissions"))) {
            granted.add(permission.getAsString());
        }
        List<String> missing = new ArrayList<>();
        for (String permission : PERMISSIONS) {
            if (!granted.contains("all") && !granted.contains(permission)) missing.add(permission);
        }
        return new ServerInfo(version, missing, null);
    }

    /**
     * Uploads a screenshot and puts it in the album. Safe to repeat: Immich recognises the same bytes.
     *
     * @return the asset id
     */
    public String upload(String fileName, byte[] png, Instant takenAt, String description) throws IOException {
        // The album comes first, so a bad key or address shows up before megabytes are sent.
        if (settings.isLink()) checkLink();
        else findOrCreateAlbum();

        String boundary = "immichscreenshots-" + UUID.randomUUID();
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        // Immich 2 requires the device fields; later versions ignore them.
        writeField(head, boundary, "deviceAssetId", fileName + "-" + png.length);
        writeField(head, boundary, "deviceId", "minecraft-immich-screenshots");
        writeField(head, boundary, "fileCreatedAt", iso(takenAt));
        writeField(head, boundary, "fileModifiedAt", iso(takenAt));
        // No "filename" field: Immich would apply that one name to the sidecar too and refuse it as "not .xmp".
        writeFileHeader(head, boundary, "sidecarData", fileName + ".xmp", "application/xml");
        head.write(Xmp.create(takenAt, description));
        write(head, "\r\n");
        writeFileHeader(head, boundary, "assetData", fileName, "image/png");
        byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);

        HttpURLConnection connection = open("POST", "/assets");
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        // Lets Immich skip known photos. Not with a link: then Immich would also skip adding them to its album.
        if (!settings.isLink()) connection.setRequestProperty("x-immich-checksum", sha1(png));
        String assetId = text(object(send(connection, head.toByteArray(), png, tail)), "id");
        if (settings.isLink()) addToLinkAlbum(assetId);
        else addToAlbum(Collections.singletonList(assetId));
        return assetId;
    }

    /** Makes sure that the shared link leads to an album and accepts photos. */
    private void checkLink() throws IOException {
        if (linkAlbum != null) return;
        linkServerMajor = Integer.parseInt(text(object(call("GET", "/server/version", null)), "major"));
        JsonObject link = object(call("GET", "/shared-links/me", null));
        if (!"ALBUM".equals(text(link, "type"))) {
            throw new ImmichException(ImmichException.Kind.LINK, "this link does not lead to an album");
        }
        if (!Boolean.parseBoolean(text(link, "allowUpload"))) {
            throw new ImmichException(ImmichException.Kind.LINK, "this link does not allow uploads");
        }
        linkAlbum = object(link.get("album"));
    }

    /** Immich 3 and later do this themselves during the upload and refuse a separate request. */
    private void addToLinkAlbum(String assetId) throws IOException {
        if (linkServerMajor >= 3) return;
        try {
            putInAlbum(text(linkAlbum, "id"), Collections.singletonList(assetId));
        } catch (ImmichException e) {
            // A refusal right after a successful upload means that this version already behaves like Immich 3.
            if (e.kind != ImmichException.Kind.LINK) throw e;
        }
    }

    /** Finds which of the given SHA-1 checksums the server already has. Keys of the result are checksums. */
    public Map<String, Existing> findExisting(Collection<String> checksums) throws IOException {
        JsonArray assets = new JsonArray();
        for (String checksum : checksums) {
            JsonObject item = new JsonObject();
            item.addProperty("id", checksum);
            item.addProperty("checksum", checksum);
            assets.add(item);
        }
        JsonObject body = new JsonObject();
        body.add("assets", assets);

        Map<String, Existing> existing = new HashMap<>();
        for (JsonElement element : array(object(call("POST", "/assets/bulk-upload-check", body)).get("results"))) {
            JsonObject result = object(element);
            JsonElement assetId = result.get("assetId");
            if (assetId == null || assetId.isJsonNull()) continue;
            JsonElement trashed = result.get("isTrashed");
            existing.put(
                text(result, "id"),
                new Existing(
                    assetId.getAsString(),
                    trashed != null && !trashed.isJsonNull() && trashed.getAsBoolean()));
        }
        return existing;
    }

    public void addToAlbum(List<String> assetIds) throws IOException {
        if (assetIds.isEmpty()) return;
        boolean cached = albumId != null;
        try {
            putInAlbum(findOrCreateAlbum(), assetIds);
        } catch (ImmichException e) {
            albumId = null;
            boolean albumMayBeGone = e.kind == ImmichException.Kind.REJECTED || e.kind == ImmichException.Kind.ADDRESS;
            if (!cached || !albumMayBeGone) throw e;
            putInAlbum(findOrCreateAlbum(), assetIds);
        }
    }

    private void putInAlbum(String album, List<String> assetIds) throws IOException {
        JsonArray ids = new JsonArray();
        for (String id : assetIds) ids.add(new JsonPrimitive(id));
        JsonObject body = new JsonObject();
        body.add("ids", ids);
        for (JsonElement element : array(call("PUT", "/albums/" + album + "/assets", body))) {
            JsonObject result = object(element);
            if (Boolean.parseBoolean(text(result, "success"))) continue;
            String error = result.has("error") ? text(result, "error") : "unknown";
            // "duplicate" means the photo is already in the album, which is what we want.
            if (!"duplicate".equals(error)) {
                throw new ImmichException(ImmichException.Kind.REJECTED, "could not add to the album: " + error);
            }
        }
    }

    private String findOrCreateAlbum() throws IOException {
        if (albumId != null) return albumId;
        for (JsonElement element : array(call("GET", "/albums", null))) {
            if (settings.album.equals(text(object(element), "albumName"))) {
                albumId = text(object(element), "id");
                return albumId;
            }
        }
        JsonObject body = new JsonObject();
        body.addProperty("albumName", settings.album);
        albumId = text(object(call("POST", "/albums", body)), "id");
        return albumId;
    }

    private JsonElement call(String method, String path, JsonObject body) throws IOException {
        HttpURLConnection connection = open(method, path);
        if (body == null) return send(connection);
        connection.setRequestProperty("Content-Type", "application/json");
        return send(
            connection,
            body.toString()
                .getBytes(StandardCharsets.UTF_8));
    }

    private HttpURLConnection open(String method, String path) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(settings.serverUrl + "/api" + path).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        // Never follow redirects: that could hand the API key or link to another host.
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "immich-screenshots");
        if (settings.shareKey != null) connection.setRequestProperty("x-immich-share-key", settings.shareKey);
        else if (settings.shareSlug != null) connection.setRequestProperty("x-immich-share-slug", settings.shareSlug);
        else connection.setRequestProperty("x-api-key", settings.apiKey);
        return connection;
    }

    private JsonElement send(HttpURLConnection connection, byte[]... body) throws IOException {
        try {
            if (body.length > 0) {
                int length = 0;
                for (byte[] part : body) length += part.length;
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(length);
                try (OutputStream out = connection.getOutputStream()) {
                    for (byte[] part : body) out.write(part);
                }
            }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw failure(status, errorMessage(connection.getErrorStream()));
            }
            return new JsonParser().parse(read(connection.getInputStream()));
        } catch (JsonParseException e) {
            throw unexpected();
        } catch (HttpRetryException e) {
            // Java reports 401 this way when the body was streamed.
            throw failure(e.responseCode(), "");
        }
    }

    private ImmichException failure(int status, String details) {
        ImmichException.Kind kind = ImmichException.kindOf(status);
        if (settings.isLink() && (kind == ImmichException.Kind.AUTH || kind == ImmichException.Kind.PERMISSION)) {
            kind = ImmichException.Kind.LINK;
        }
        return new ImmichException(kind, "HTTP " + status + details);
    }

    private static String errorMessage(InputStream stream) {
        if (stream == null) return "";
        try {
            JsonElement message = new JsonParser().parse(read(stream))
                .getAsJsonObject()
                .get("message");
            String text = message.isJsonPrimitive() ? message.getAsString() : message.toString();
            return ": " + (text.length() > 200 ? text.substring(0, 200) : text);
        } catch (IOException | RuntimeException e) {
            return ""; // A proxy's HTML page or no body; the status says enough.
        }
    }

    private static String read(InputStream stream) throws IOException {
        try (InputStream in = stream) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static JsonObject object(JsonElement element) throws ImmichException {
        if (element == null || !element.isJsonObject()) throw unexpected();
        return element.getAsJsonObject();
    }

    private static JsonArray array(JsonElement element) throws ImmichException {
        if (element == null || !element.isJsonArray()) throw unexpected();
        return element.getAsJsonArray();
    }

    private static String text(JsonObject object, String key) throws ImmichException {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive()) throw unexpected();
        return value.getAsString();
    }

    private static ImmichException unexpected() {
        return new ImmichException(ImmichException.Kind.ADDRESS, "the answer does not look like Immich");
    }

    private static void writeField(ByteArrayOutputStream out, String boundary, String name, String value)
        throws IOException {
        write(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n");
        write(out, value + "\r\n");
    }

    private static void writeFileHeader(ByteArrayOutputStream out, String boundary, String name, String fileName,
        String type) throws IOException {
        write(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"; filename=\"");
        write(out, fileName.replaceAll("[\"\\r\\n]", "_") + "\"\r\nContent-Type: " + type + "\r\n\r\n");
    }

    private static void write(ByteArrayOutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
    }

    /** Immich 4 insists on seconds being present, which Instant.toString always provides. */
    private static String iso(Instant instant) {
        return instant.toString();
    }

    public static String sha1(byte[] data) {
        try {
            StringBuilder hex = new StringBuilder(40);
            for (byte b : MessageDigest.getInstance("SHA-1")
                .digest(data)) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
