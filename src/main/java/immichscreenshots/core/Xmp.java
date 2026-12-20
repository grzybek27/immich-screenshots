package immichscreenshots.core;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/** Builds the XMP sidecar from which Immich reads the description and the local time. */
final class Xmp {

    private Xmp() {}

    static byte[] create(Instant takenAt, String description) {
        String date = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
            takenAt.truncatedTo(ChronoUnit.SECONDS)
                .atZone(ZoneId.systemDefault()));
        StringBuilder xml = new StringBuilder();
        xml.append("<?xpacket begin=\"\uFEFF\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>\n");
        xml.append("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">\n");
        xml.append("<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n");
        xml.append("<rdf:Description rdf:about=\"\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"");
        xml.append(" xmlns:exif=\"http://ns.adobe.com/exif/1.0/\">\n");
        xml.append("<exif:DateTimeOriginal>")
            .append(date)
            .append("</exif:DateTimeOriginal>\n");
        if (description != null && !description.isEmpty()) {
            xml.append("<dc:description><rdf:Alt><rdf:li xml:lang=\"x-default\">")
                .append(escape(description))
                .append("</rdf:li></rdf:Alt></dc:description>\n");
        }
        xml.append("</rdf:Description>\n</rdf:RDF>\n</x:xmpmeta>\n<?xpacket end=\"w\"?>\n");
        return xml.toString()
            .getBytes(StandardCharsets.UTF_8);
    }

    private static String escape(String text) {
        return text.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "")
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;");
    }
}
