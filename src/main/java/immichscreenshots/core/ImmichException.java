package immichscreenshots.core;

import java.io.IOException;

/** The server answered, but not with success. Plain IOExceptions mean it could not be reached. */
public class ImmichException extends IOException {

    private static final long serialVersionUID = 1L;

    public enum Kind {

        /** The API key is wrong. */
        AUTH,
        /** The API key lacks a permission. */
        PERMISSION,
        /** The shared link is wrong, expired, password protected or does not accept photos. */
        LINK,
        /** The address does not lead to an Immich API. */
        ADDRESS,
        /** Temporary server trouble; worth repeating. */
        TEMPORARY,
        /** The server refused this particular request. */
        REJECTED;

        /** Every other upload would fail the same way until the user changes something. */
        public boolean needsUser() {
            return this == AUTH || this == PERMISSION || this == LINK || this == ADDRESS;
        }
    }

    public final Kind kind;

    public ImmichException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    static Kind kindOf(int status) {
        if (status == 401) return Kind.AUTH;
        if (status == 403) return Kind.PERMISSION;
        if (status == 404 || status == 405 || (status >= 300 && status < 400)) return Kind.ADDRESS;
        if (status == 408 || status == 429 || status >= 500) return Kind.TEMPORARY;
        return Kind.REJECTED;
    }
}
