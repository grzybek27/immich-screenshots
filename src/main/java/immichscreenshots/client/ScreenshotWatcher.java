package immichscreenshots.client;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import immichscreenshots.core.Screenshots;
import immichscreenshots.core.Settings;

/**
 * Queues every PNG that appears in the screenshots folder. Watching the folder instead of patching the game keeps the
 * mod independent of how other mods take or save screenshots.
 */
class ScreenshotWatcher {

    private static final long WRITE_TIMEOUT_MS = 60_000;
    private static final long WRITE_POLL_MS = 100;

    private final Path folder;
    private final ClientProxy mod;
    private final WatchService watcher;
    private final ExecutorService finisher = Executors
        .newSingleThreadExecutor(task -> daemon(task, "Immich screenshots"));

    ScreenshotWatcher(Path folder, ClientProxy mod) throws IOException {
        this.folder = folder;
        this.mod = mod;
        this.watcher = folder.getFileSystem()
            .newWatchService();
        folder.register(watcher, StandardWatchEventKinds.ENTRY_CREATE);
    }

    void start() {
        daemon(this::run, "Immich folder watcher").start();
    }

    private static Thread daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }

    private void run() {
        try {
            WatchKey key;
            do {
                key = watcher.take();
                for (WatchEvent<?> event : key.pollEvents()) {
                    if (event.kind() == StandardWatchEventKinds.OVERFLOW) {
                        ClientProxy.LOG.warn("Some new screenshots may have been missed; /immich import finds them");
                        continue;
                    }
                    Path file = folder.resolve((Path) event.context());
                    if (Screenshots.isScreenshot(file)) onCreated(file);
                }
            } while (key.reset());
            ClientProxy.LOG.warn("The screenshots folder is gone; restart the game to watch it again");
        } catch (InterruptedException | ClosedWatchServiceException e) {
            // The game is closing.
        }
    }

    private void onCreated(Path file) {
        Settings settings = mod.settings();
        if (!settings.enabled) return;
        if (!settings.hasCredentials()) {
            mod.onMainThread(mod::hintAtSetup);
            return;
        }
        // Read the position right away, before the player moves on; the file may take longer to be written.
        CompletableFuture<String> description = new CompletableFuture<>();
        if (settings.describe) {
            mod.onMainThread(() -> {
                try {
                    description.complete(GameDescription.create());
                } catch (RuntimeException e) {
                    description.completeExceptionally(e);
                }
            });
        } else {
            description.complete(null);
        }
        finisher.execute(() -> finish(file, description));
    }

    private void finish(Path file, CompletableFuture<String> description) {
        try {
            long deadline = System.currentTimeMillis() + WRITE_TIMEOUT_MS;
            while (!Screenshots.isComplete(file)) {
                if (System.currentTimeMillis() > deadline) {
                    ClientProxy.LOG.warn("{} is not a finished PNG file, skipping it", file.getFileName());
                    return;
                }
                Thread.sleep(WRITE_POLL_MS);
            }
            String text = null;
            try {
                text = description.get(5, TimeUnit.SECONDS);
            } catch (ExecutionException | TimeoutException e) {
                ClientProxy.LOG.warn("No description for {}: {}", file.getFileName(), e.toString());
            }
            mod.queue()
                .add(file, Screenshots.takenAt(file), text, false);
        } catch (IOException e) {
            ClientProxy.LOG.warn("Cannot queue {}: {}", file.getFileName(), e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread()
                .interrupt();
        }
    }
}
