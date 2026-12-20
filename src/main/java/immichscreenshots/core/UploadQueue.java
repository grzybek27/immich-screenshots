package immichscreenshots.core;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

/** Sends screenshots one by one in the background. Waiting ones are kept on disk, so a restart loses nothing. */
public class UploadQueue {

    private static final Logger LOG = LogManager.getLogger("immichscreenshots");
    private static final long FIRST_DELAY_MS = 10_000;
    private static final long MAX_DELAY_MS = 10 * 60_000;

    /** Called from the upload thread. */
    public interface Listener {

        void uploaded(String fileName, String url);

        /** This one screenshot was given up on; the file stays on disk. */
        void rejected(String fileName, String reason);

        /** The server is unavailable; uploads will be repeated automatically. */
        void waiting(int queued, String reason);

        /** Nothing more will be sent until the user fixes the settings. */
        void paused(int queued, ImmichException reason);

        void importFinished(int sent, int failed);
    }

    /** Saved as JSON. */
    private static class Item {

        String path;
        long takenAt;
        String description;
        boolean imported;
    }

    private final Path store;
    private final Listener listener;
    private final long firstDelayMs;
    private final Gson gson = new Gson();

    // Everything below is guarded by "this".
    private final List<Item> items = new ArrayList<>();
    private Settings settings;
    private ImmichClient client;
    private boolean paused;
    private int failures;
    private long retryAt;
    private int importSent;
    private int importFailed;

    public UploadQueue(Path store, Settings settings, Listener listener) {
        this(store, settings, listener, FIRST_DELAY_MS);
    }

    UploadQueue(Path store, Settings settings, Listener listener, long firstDelayMs) {
        this.store = store;
        this.listener = listener;
        this.firstDelayMs = firstDelayMs;
        this.settings = settings;
        this.client = new ImmichClient(settings);
        load();
    }

    public void start() {
        Thread thread = new Thread(this::run, "Immich upload");
        thread.setDaemon(true);
        thread.start();
    }

    public synchronized void applySettings(Settings newSettings) {
        settings = newSettings;
        client = new ImmichClient(newSettings);
        retryNow();
    }

    public synchronized void retryNow() {
        paused = false;
        failures = 0;
        retryAt = 0;
        notifyAll();
    }

    public synchronized int size() {
        return items.size();
    }

    /** @return false if the file is already waiting */
    public synchronized boolean add(Path file, Instant takenAt, String description, boolean imported) {
        String path = file.toAbsolutePath()
            .toString();
        int firstImported = items.size();
        for (int i = items.size() - 1; i >= 0; i--) {
            if (items.get(i).path.equals(path)) return false;
            if (items.get(i).imported) firstImported = i;
        }
        Item item = new Item();
        item.path = path;
        item.takenAt = takenAt.toEpochMilli();
        item.description = description;
        item.imported = imported;
        // Fresh screenshots go ahead of a long import.
        items.add(imported ? items.size() : firstImported, item);
        save();
        notifyAll();
        return true;
    }

    private void run() {
        while (true) {
            try {
                Item item;
                ImmichClient currentClient;
                Settings currentSettings;
                synchronized (this) {
                    waitUntilReady();
                    item = items.get(0);
                    currentClient = client;
                    currentSettings = settings;
                }
                process(item, currentClient, currentSettings);
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                LOG.error("Unexpected upload error", e);
                scheduleRetry();
            }
        }
    }

    private synchronized void waitUntilReady() throws InterruptedException {
        while (true) {
            long delay = retryAt - System.currentTimeMillis();
            if (items.isEmpty() || paused || !settings.isActive()) wait();
            else if (delay > 0) wait(delay);
            else return;
        }
    }

    private void process(Item item, ImmichClient currentClient, Settings currentSettings) {
        Path file = Paths.get(item.path);
        String name = file.getFileName()
            .toString();
        byte[] png;
        try {
            png = Files.readAllBytes(file);
        } catch (IOException e) {
            LOG.warn("Cannot read {}, skipping it: {}", name, e.toString());
            if (Files.exists(file)) listener.rejected(name, e.toString());
            finish(item, false);
            return;
        }

        try {
            String id = currentClient.upload(name, png, Instant.ofEpochMilli(item.takenAt), item.description);
            LOG.info("Uploaded {}", name);
            if (!item.imported) listener.uploaded(name, currentSettings.photoUrl(id));
            finish(item, true);
        } catch (ImmichException e) {
            LOG.warn("Upload of {} failed: {}", name, e.getMessage());
            if (e.kind == ImmichException.Kind.REJECTED) {
                listener.rejected(name, e.getMessage());
                finish(item, false);
            } else if (e.kind.needsUser()) {
                pause(currentClient, e);
            } else {
                retryLater(currentClient, e.getMessage());
            }
        } catch (IOException e) {
            LOG.warn("Upload of {} failed: {}", name, e.toString());
            retryLater(currentClient, e.toString());
        }
    }

    private void pause(ImmichClient usedClient, ImmichException reason) {
        int queued;
        synchronized (this) {
            // The user may have changed the settings during the attempt; then this failure no longer counts.
            if (usedClient != client) return;
            paused = true;
            queued = items.size();
        }
        listener.paused(queued, reason);
    }

    private void retryLater(ImmichClient usedClient, String reason) {
        int queued;
        synchronized (this) {
            if (usedClient != client) return;
            scheduleRetry();
            if (failures > 1) return; // Tell the user once, not on every attempt.
            queued = items.size();
        }
        listener.waiting(queued, reason);
    }

    private synchronized void scheduleRetry() {
        retryAt = System.currentTimeMillis() + Math.min(MAX_DELAY_MS, firstDelayMs << Math.min(failures, 10));
        failures++;
    }

    private void finish(Item item, boolean sent) {
        int totalSent;
        int totalFailed;
        synchronized (this) {
            items.remove(item);
            failures = 0;
            save();
            if (!item.imported) return;
            if (sent) importSent++;
            else importFailed++;
            for (Item other : items) if (other.imported) return;
            totalSent = importSent;
            totalFailed = importFailed;
            importSent = 0;
            importFailed = 0;
        }
        listener.importFinished(totalSent, totalFailed);
    }

    private void load() {
        if (!Files.exists(store)) return;
        try (Reader in = Files.newBufferedReader(store, StandardCharsets.UTF_8)) {
            Item[] saved = gson.fromJson(in, Item[].class);
            if (saved == null) return;
            for (Item item : saved) if (item != null && item.path != null) items.add(item);
        } catch (IOException | JsonParseException e) {
            LOG.error("Cannot read the saved upload queue", e);
        }
    }

    private void save() {
        Path temporary = store.resolveSibling(store.getFileName() + ".tmp");
        try {
            Files.createDirectories(store.getParent());
            try (Writer out = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                gson.toJson(items, out);
            }
            Files.move(temporary, store, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOG.error("Cannot save the upload queue", e);
        }
    }
}
