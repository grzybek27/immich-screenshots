package immichscreenshots.core;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Immutable snapshot of the user's settings. */
public final class Settings {

    public static final String DEFAULT_ALBUM = "Minecraft";

    /** A shared link: https://server/share/KEY, or https://server/s/NAME when its owner gave it a custom name. */
    private static final Pattern LINK = Pattern.compile("(.*)/(share|s)/([^/?#]+)(/photos(/[^/?#]*)?)?/*");

    public final boolean enabled;
    /** What the user entered, tidied up: the server root or the whole shared link. "" when invalid. */
    public final String address;
    /** Key of the shared album link, or null. */
    public final String shareKey;
    /** Custom name of the shared album link, or null. */
    public final String shareSlug;
    /** Server root without a trailing slash or "/api", or "" when missing or invalid. */
    public final String serverUrl;
    public final String apiKey;
    public final String album;
    public final boolean describe;
    public final boolean chatMessages;

    public Settings(boolean enabled, String address, String apiKey, String album, boolean describe,
        boolean chatMessages) {
        this.enabled = enabled;
        Matcher link = LINK.matcher(address.trim());
        boolean isLink = link.matches();
        this.serverUrl = normalizeUrl(isLink ? link.group(1) : address);
        boolean validLink = isLink && !serverUrl.isEmpty();
        boolean byKey = validLink && "share".equals(link.group(2));
        this.shareKey = byKey ? link.group(3) : null;
        this.shareSlug = validLink && !byKey ? link.group(3) : null;
        this.address = validLink ? serverUrl + "/" + link.group(2) + "/" + link.group(3) : serverUrl;
        this.apiKey = apiKey.trim();
        this.album = album.trim()
            .isEmpty() ? DEFAULT_ALBUM : album.trim();
        this.describe = describe;
        this.chatMessages = chatMessages;
    }

    /** With a shared link neither the API key nor the album name is used. */
    public boolean isLink() {
        return shareKey != null || shareSlug != null;
    }

    public boolean hasCredentials() {
        return isLink() || !serverUrl.isEmpty() && !apiKey.isEmpty();
    }

    /** The web page of a photo. People with only the link can open it through that link alone. */
    public String photoUrl(String assetId) {
        return address + "/photos/" + assetId;
    }

    public boolean isActive() {
        return enabled && hasCredentials();
    }

    /** Returns the server root, or "" if the text is not a usable http(s) address. */
    public static String normalizeUrl(String text) {
        String url = text.trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        if (url.endsWith("/api")) url = url.substring(0, url.length() - 4);
        try {
            URI uri = new URI(url);
            boolean http = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            boolean plain = uri.getRawQuery() == null && uri.getRawFragment() == null && uri.getRawUserInfo() == null;
            return http && plain && uri.getHost() != null ? url : "";
        } catch (URISyntaxException e) {
            return "";
        }
    }
}
