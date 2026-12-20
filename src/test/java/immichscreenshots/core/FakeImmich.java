package immichscreenshots.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** An in-memory stand-in that follows the Immich 4 API description. */
class FakeImmich implements AutoCloseable {

    static final String KEY = "good-key";
    static final String SHARE_KEY = "good-share";
    static final String SHARE_SLUG = "good-slug";
    static final String SHARED_ALBUM = "shared-album";

    final Map<String, String> assetIdByChecksum = new LinkedHashMap<>();
    final Map<String, Map<String, String>> fieldsByAsset = new LinkedHashMap<>();
    final Set<String> trashed = new LinkedHashSet<>();
    final Map<String, String> albumNames = new LinkedHashMap<>();
    final Map<String, Set<String>> albumAssets = new LinkedHashMap<>();
    final List<String> requests = new ArrayList<>();
    List<String> permissions = new ArrayList<>();
    /** When set, every request gets this status. */
    volatile int failWith;
    /** When set, uploads get this status. */
    volatile int failUploadsWith;

    volatile int major = 4;
    volatile boolean linkAllowsUpload = true;

    private final HttpServer server;
    private int nextId = 1;

    FakeImmich() throws IOException {
        this(0);
    }

    FakeImmich(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newCachedThreadPool(task -> {
            Thread thread = new Thread(task);
            thread.setDaemon(true);
            return thread;
        }));
        server.start();
        permissions.add("all");
    }

    int port() {
        return server.getAddress()
            .getPort();
    }

    Settings settings() {
        return settings(KEY);
    }

    Settings settings(String key) {
        return new Settings(true, "http://127.0.0.1:" + port() + "/", key, "Minecraft", true, true);
    }

    Settings linkSettings(String link) {
        albumNames.put(SHARED_ALBUM, "Friends");
        albumAssets.putIfAbsent(SHARED_ALBUM, new LinkedHashSet<>());
        return new Settings(true, "http://127.0.0.1:" + port() + link, "", "", true, true);
    }

    private static boolean isLink(HttpExchange exchange) {
        return SHARE_KEY.equals(
            exchange.getRequestHeaders()
                .getFirst("x-immich-share-key"))
            || SHARE_SLUG.equals(
                exchange.getRequestHeaders()
                    .getFirst("x-immich-share-slug"));
    }

    synchronized Set<String> onlyAlbum() {
        if (albumAssets.size() != 1) throw new AssertionError("albums: " + albumNames);
        return albumAssets.values()
            .iterator()
            .next();
    }

    synchronized int uploads() {
        int count = 0;
        for (String request : requests) if (request.equals("POST /api/assets")) count++;
        return count;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        byte[] body = readAll(exchange.getRequestBody());
        int status = 200;
        String answer;
        synchronized (this) {
            String request = exchange.getRequestMethod() + " "
                + exchange.getRequestURI()
                    .getPath();
            requests.add(request);
            if (failWith != 0) {
                status = failWith;
                answer = "<html>proxy error</html>";
            } else if (request.equals("GET /api/server/version")) {
                answer = "{\"major\":" + major + ",\"minor\":0,\"patch\":0,\"prerelease\":null,\"featureLevel\":1}";
            } else if (!isLink(exchange) && !KEY.equals(
                exchange.getRequestHeaders()
                    .getFirst("x-api-key"))) {
                        status = 401;
                        exchange.getResponseHeaders()
                            .add("WWW-Authenticate", "Bearer");
                        answer = "{\"message\":\"Invalid API key\"}";
                    } else {
                        try {
                            answer = answer(request, exchange, body);
                        } catch (NotFound e) {
                            status = e.status;
                            answer = "{\"message\":\"Not found or no access\"}";
                        }
                    }
        }
        byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody()
            .write(bytes);
        exchange.close();
    }

    private static class NotFound extends Exception {

        final int status;

        NotFound(int status) {
            this.status = status;
        }
    }

    private String answer(String request, HttpExchange exchange, byte[] body) throws NotFound {
        JsonObject answer = new JsonObject();
        JsonArray list = new JsonArray();
        if (isLink(exchange)) {
            if (request.equals("GET /api/shared-links/me")) {
                JsonObject album = new JsonObject();
                album.addProperty("id", SHARED_ALBUM);
                album.addProperty("albumName", "Friends");
                answer.addProperty("type", "ALBUM");
                answer.addProperty("allowUpload", linkAllowsUpload);
                answer.add("album", album);
                return answer.toString();
            }
            boolean upload = request.equals("POST /api/assets");
            boolean addToAlbum = major < 3 && request.equals("PUT /api/albums/" + SHARED_ALBUM + "/assets");
            if (upload && !linkAllowsUpload) throw new NotFound(401);
            if (!upload && !addToAlbum) throw new NotFound(403);
        }
        if (request.equals("GET /api/api-keys/me")) {
            for (String permission : permissions) list.add(new JsonPrimitive(permission));
            answer.add("permissions", list);
            return answer.toString();
        }
        if (request.equals("GET /api/albums")) {
            for (Map.Entry<String, String> album : albumNames.entrySet()) {
                JsonObject item = new JsonObject();
                item.addProperty("id", album.getKey());
                item.addProperty("albumName", album.getValue());
                list.add(item);
            }
            return list.toString();
        }
        if (request.equals("POST /api/albums")) {
            String id = "album-" + nextId++;
            albumNames.put(
                id,
                json(body).get("albumName")
                    .getAsString());
            albumAssets.put(id, new LinkedHashSet<>());
            answer.addProperty("id", id);
            return answer.toString();
        }
        if (request.startsWith("PUT /api/albums/") && request.endsWith("/assets")) {
            String id = request.substring("PUT /api/albums/".length(), request.length() - "/assets".length());
            if (!albumAssets.containsKey(id)) throw new NotFound(400);
            for (JsonElement asset : json(body).getAsJsonArray("ids")) {
                boolean added = albumAssets.get(id)
                    .add(asset.getAsString());
                JsonObject item = new JsonObject();
                item.add("id", asset);
                item.addProperty("success", added);
                if (!added) item.addProperty("error", "duplicate");
                list.add(item);
            }
            return list.toString();
        }
        if (request.equals("POST /api/assets/bulk-upload-check")) {
            for (JsonElement element : json(body).getAsJsonArray("assets")) {
                JsonObject asset = element.getAsJsonObject();
                String known = assetIdByChecksum.get(
                    asset.get("checksum")
                        .getAsString());
                JsonObject item = new JsonObject();
                item.add("id", asset.get("id"));
                item.addProperty("action", known == null ? "accept" : "reject");
                if (known != null) {
                    item.addProperty("reason", "duplicate");
                    item.addProperty("assetId", known);
                    item.addProperty("isTrashed", trashed.contains(known));
                }
                list.add(item);
            }
            answer.add("results", list);
            return answer.toString();
        }
        if (request.equals("POST /api/assets")) {
            if (failUploadsWith != 0) throw new NotFound(failUploadsWith);
            return upload(exchange, body, answer);
        }
        throw new NotFound(404);
    }

    private String upload(HttpExchange exchange, byte[] body, JsonObject answer) throws NotFound {
        String type = exchange.getRequestHeaders()
            .getFirst("Content-Type");
        Map<String, String> fields = multipart(body, type.substring(type.indexOf("boundary=") + 9));
        for (String required : new String[] { "assetData", "fileCreatedAt", "fileModifiedAt" }) {
            if (!fields.containsKey(required)) throw new NotFound(400);
        }
        String checksum = ImmichClient.sha1(
            fields.get("assetData")
                .getBytes(StandardCharsets.ISO_8859_1));
        boolean link = isLink(exchange);
        // With the header Immich answers early for duplicates, without adding them to the album of the link.
        if (link == exchange.getRequestHeaders()
            .containsKey("x-immich-checksum")) throw new NotFound(400);
        if (!link && !checksum.equals(
            exchange.getRequestHeaders()
                .getFirst("x-immich-checksum")))
            throw new NotFound(400);
        String id = assetIdByChecksum.get(checksum);
        answer.addProperty("status", id == null ? "created" : "duplicate");
        if (id == null) {
            id = "asset-" + nextId++;
            assetIdByChecksum.put(checksum, id);
            fieldsByAsset.put(id, fields);
        }
        if (link && major >= 3) albumAssets.get(SHARED_ALBUM)
            .add(id);
        answer.addProperty("id", id);
        return answer.toString();
    }

    /** Values are Latin-1 strings, so that bytes survive unchanged. */
    private static Map<String, String> multipart(byte[] body, String boundary) throws NotFound {
        Map<String, String> fields = new LinkedHashMap<>();
        String text = "\r\n" + new String(body, StandardCharsets.ISO_8859_1);
        String[] parts = text.split("\r\n--" + boundary, -1);
        if (!parts[parts.length - 1].equals("--\r\n")) throw new IllegalArgumentException("unterminated body");
        for (int i = 1; i < parts.length - 1; i++) {
            int split = parts[i].indexOf("\r\n\r\n");
            String header = parts[i].substring(0, split);
            int start = header.indexOf("name=\"") + 6;
            String name = header.substring(start, header.indexOf('"', start));
            int fileName = header.indexOf("filename=\"");
            if (fileName >= 0) {
                // Immich 3 and 4 check every file against the "filename" field when it was sent before the file.
                String checked = fields.containsKey("filename") ? fields.get("filename")
                    : header.substring(fileName + 10, header.indexOf('"', fileName + 10));
                if (!checked.endsWith(name.equals("sidecarData") ? ".xmp" : ".png")) throw new NotFound(400);
            }
            fields.put(name, parts[i].substring(split + 4));

        }
        return fields;
    }

    private static JsonObject json(byte[] body) {
        return new JsonParser().parse(new String(body, StandardCharsets.UTF_8))
            .getAsJsonObject();
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        return out.toByteArray();
    }
}
