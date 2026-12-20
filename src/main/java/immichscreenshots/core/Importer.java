package immichscreenshots.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Finds old screenshots that Immich does not have yet and queues them. */
public final class Importer {

    private static final int BATCH = 100;

    private Importer() {}

    public static final class Result {

        public int queued;
        public int alreadyThere;
        /** In Immich's trash: the user deleted them on purpose, so they are left alone. */
        public int trashed;
    }

    public static Result run(Path folder, Settings settings, UploadQueue queue) throws IOException {
        ImmichClient client = new ImmichClient(settings);
        Result result = new Result();
        List<Path> files = Screenshots.list(folder);
        if (settings.isLink()) {
            // A shared link may not ask what the server has, so everything is sent and Immich drops the duplicates.
            for (Path file : files) {
                if (Screenshots.isComplete(file) && queue.add(file, Screenshots.takenAt(file), null, true)) {
                    result.queued++;
                }
            }
            return result;
        }
        for (int from = 0; from < files.size(); from += BATCH) {
            importBatch(files.subList(from, Math.min(files.size(), from + BATCH)), client, queue, result);
        }
        return result;
    }

    private static void importBatch(List<Path> files, ImmichClient client, UploadQueue queue, Result result)
        throws IOException {
        Map<String, Path> byChecksum = new LinkedHashMap<>();
        for (Path file : files) {
            if (Screenshots.isComplete(file)) byChecksum.put(ImmichClient.sha1(Files.readAllBytes(file)), file);
        }
        if (byChecksum.isEmpty()) return;

        Map<String, ImmichClient.Existing> existing = client.findExisting(byChecksum.keySet());
        List<String> toAlbum = new ArrayList<>();
        for (ImmichClient.Existing asset : existing.values()) {
            if (asset.trashed) result.trashed++;
            else toAlbum.add(asset.assetId);
        }
        client.addToAlbum(toAlbum);
        result.alreadyThere += toAlbum.size();

        for (Map.Entry<String, Path> entry : byChecksum.entrySet()) {
            if (existing.containsKey(entry.getKey())) continue;
            Path file = entry.getValue();
            if (queue.add(file, Screenshots.takenAt(file), null, true)) result.queued++;
        }
    }
}
