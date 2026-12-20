package immichscreenshots.core;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Helpers for the screenshot files on disk. */
public final class Screenshots {

    private static final DateTimeFormatter NAME_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss");
    private static final int NAME_DATE_LENGTH = 19;
    /** The fixed last chunk of every PNG file. */
    private static final byte[] PNG_END = { 0, 0, 0, 0, 'I', 'E', 'N', 'D', (byte) 0xAE, 0x42, 0x60, (byte) 0x82 };

    private Screenshots() {}

    public static boolean isScreenshot(Path file) {
        return file.getFileName()
            .toString()
            .toLowerCase(Locale.ROOT)
            .endsWith(".png");
    }

    public static List<Path> list(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) return new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(Screenshots::isScreenshot)
                .filter(Files::isRegularFile)
                .sorted()
                .collect(Collectors.toList());
        }
    }

    /** True once the game has finished writing the file. */
    public static boolean isComplete(Path file) {
        try (RandomAccessFile in = new RandomAccessFile(file.toFile(), "r")) {
            if (in.length() < PNG_END.length) return false;
            byte[] end = new byte[PNG_END.length];
            in.seek(in.length() - end.length);
            in.readFully(end);
            return Arrays.equals(end, PNG_END);
        } catch (IOException e) {
            return false; // Still locked by the writer, or gone.
        }
    }

    /** The time in the file name survives copying, so it is better than the file's own date. */
    public static Instant takenAt(Path file) throws IOException {
        String name = file.getFileName()
            .toString();
        if (name.length() >= NAME_DATE_LENGTH) {
            try {
                return LocalDateTime.parse(name.substring(0, NAME_DATE_LENGTH), NAME_DATE)
                    .atZone(ZoneId.systemDefault())
                    .toInstant();
            } catch (DateTimeException e) {
                // Not the game's usual name.
            }
        }
        return Files.getLastModifiedTime(file)
            .toInstant();
    }
}
