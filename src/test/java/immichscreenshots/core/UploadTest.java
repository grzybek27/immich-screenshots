package immichscreenshots.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UploadTest {

    @TempDir
    Path folder;

    private FakeImmich immich;
    private final List<String> events = new CopyOnWriteArrayList<>();

    private final UploadQueue.Listener listener = new UploadQueue.Listener() {

        @Override
        public void uploaded(String fileName, String url) {
            events.add("uploaded " + fileName + " " + url);
        }

        @Override
        public void rejected(String fileName, String reason) {
            events.add("rejected " + fileName + " " + reason);
        }

        @Override
        public void waiting(int queued, String reason) {
            events.add("waiting " + queued);
        }

        @Override
        public void paused(int queued, ImmichException reason) {
            events.add("paused " + queued + " " + reason.kind);
        }

        @Override
        public void importFinished(int sent, int failed) {
            events.add("import " + sent + " " + failed);
        }
    };

    @BeforeEach
    void start() throws IOException {
        immich = new FakeImmich();
    }

    @AfterEach
    void stop() {
        immich.close();
    }

    private Path screenshot(String name, int color) throws IOException {
        BufferedImage image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, color);
        Path file = folder.resolve(name);
        ImageIO.write(image, "png", file.toFile());
        return file;
    }

    private UploadQueue queue(Settings settings) {
        UploadQueue queue = new UploadQueue(folder.resolve("state/queue.json"), settings, listener, 50);
        queue.start();
        return queue;
    }

    private void await(String what, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (!condition.getAsBoolean()) {
            assertTrue(System.currentTimeMillis() < deadline, "timed out: " + what + ", events: " + events);
            Thread.sleep(10);
        }
    }

    @Test
    void uploadsWithDescriptionIntoNewAlbum() throws Exception {
        Path file = screenshot("2026-12-20_10.16.33.png", 1);
        String description = "Minecraft\nŚwiat: Tom & <Jerry>";
        UploadQueue queue = queue(immich.settings());
        queue.add(file, Screenshots.takenAt(file), description, false);
        await("upload", () -> queue.size() == 0);

        assertEquals(
            "[Minecraft]",
            immich.albumNames.values()
                .toString());
        String id = immich.onlyAlbum()
            .iterator()
            .next();
        assertEquals(
            "uploaded 2026-12-20_10.16.33.png http://127.0.0.1:" + immich.port() + "/photos/" + id,
            events.get(0));

        Map<String, String> fields = immich.fieldsByAsset.get(id);
        Instant expected = LocalDateTime.of(2026, 12, 20, 10, 16, 33)
            .atZone(ZoneId.systemDefault())
            .toInstant();
        assertEquals(expected.toString(), fields.get("fileCreatedAt"));
        byte[] xmp = fields.get("sidecarData")
            .getBytes(StandardCharsets.ISO_8859_1);
        assertEquals(
            description,
            DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(new ByteArrayInputStream(xmp))
                .getElementsByTagName("rdf:li")
                .item(0)
                .getTextContent());
    }

    @Test
    void reusesExistingAlbumAndRecreatesDeletedOne() throws Exception {
        ImmichClient client = new ImmichClient(immich.settings());
        client.upload("a.png", Files.readAllBytes(screenshot("a.png", 1)), Instant.now(), null);
        new ImmichClient(immich.settings())
            .upload("b.png", Files.readAllBytes(screenshot("b.png", 2)), Instant.now(), null);
        assertEquals(
            2,
            immich.onlyAlbum()
                .size());

        immich.albumNames.clear();
        immich.albumAssets.clear();
        client.upload("c.png", Files.readAllBytes(screenshot("c.png", 3)), Instant.now(), null);
        assertEquals(
            1,
            immich.onlyAlbum()
                .size());
    }

    @Test
    void repeatsUntilServerIsBackAndWarnsOnce() throws Exception {
        immich.failWith = 502;
        UploadQueue queue = queue(immich.settings());
        queue.add(screenshot("a.png", 1), Instant.now(), null, false);
        await("several attempts", () -> immich.requests.size() >= 3);
        assertEquals(Arrays.asList("waiting 1"), events);
        immich.failWith = 0;
        await("upload", () -> queue.size() == 0);
        assertEquals(
            1,
            immich.onlyAlbum()
                .size());
    }

    @Test
    void survivesRestartWhileServerIsDown() throws Exception {
        int port = immich.port();
        Settings settings = immich.settings();
        immich.close();
        UploadQueue first = new UploadQueue(folder.resolve("state/queue.json"), settings, listener, 60_000);
        first.start();
        first.add(screenshot("a.png", 1), Instant.now(), "opis", false);
        await("failure", () -> events.contains("waiting 1"));

        immich = new FakeImmich(port);
        UploadQueue second = queue(settings);
        await("upload", () -> second.size() == 0);
        assertEquals(1, immich.uploads());
        assertEquals(0, new UploadQueue(folder.resolve("state/queue.json"), settings, listener).size());
    }

    @Test
    void wrongKeyPausesUntilSettingsChange() throws Exception {
        UploadQueue queue = queue(immich.settings("bad-key"));
        queue.add(screenshot("a.png", 1), Instant.now(), null, false);
        queue.add(screenshot("b.png", 2), Instant.now(), null, false);
        await("pause", () -> !events.isEmpty());
        Thread.sleep(200);
        assertEquals(1, events.size());
        assertTrue(
            events.get(0)
                .endsWith("AUTH"));
        assertEquals(2, queue.size());

        queue.applySettings(immich.settings());
        await("upload", () -> queue.size() == 0);
        assertEquals(
            2,
            immich.onlyAlbum()
                .size());
    }

    @Test
    void rejectedScreenshotDoesNotBlockOthers() throws Exception {
        immich.failUploadsWith = 413;
        UploadQueue queue = queue(immich.settings());
        Path file = screenshot("a.png", 1);
        queue.add(file, Instant.now(), null, false);
        await("rejection", () -> queue.size() == 0);
        assertTrue(
            events.get(0)
                .startsWith("rejected a.png HTTP 413"));
        assertTrue(Files.exists(file));

        immich.failUploadsWith = 0;
        queue.add(screenshot("b.png", 2), Instant.now(), null, false);
        await("upload", () -> immich.uploads() == 2 && queue.size() == 0);
    }

    @Test
    void importSkipsTrashedAndUnfinishedAndAddsKnownToAlbum() throws Exception {
        Path known = screenshot("known.png", 1);
        Path trashed = screenshot("trashed.png", 2);
        screenshot("new1.png", 3);
        screenshot("new2.png", 4);
        Files.write(folder.resolve("broken.png"), new byte[100]);
        Files.write(folder.resolve("notes.txt"), new byte[10]);
        immich.assetIdByChecksum.put(ImmichClient.sha1(Files.readAllBytes(known)), "known-id");
        immich.assetIdByChecksum.put(ImmichClient.sha1(Files.readAllBytes(trashed)), "trashed-id");
        immich.trashed.add("trashed-id");

        UploadQueue queue = queue(immich.settings());
        Importer.Result result = Importer.run(folder, immich.settings(), queue);
        assertEquals(2, result.queued);
        assertEquals(1, result.alreadyThere);
        assertEquals(1, result.trashed);
        await("import", () -> queue.size() == 0 && events.size() > 0);
        assertEquals(
            3,
            immich.onlyAlbum()
                .size());
        assertFalse(
            immich.onlyAlbum()
                .contains("trashed-id"));

        Importer.Result again = Importer.run(folder, immich.settings(), queue);
        assertEquals(0, again.queued);
        assertEquals(3, again.alreadyThere);
    }

    @Test
    void freshScreenshotsOvertakeImport() throws Exception {
        Settings off = new Settings(false, immich.settings().serverUrl, FakeImmich.KEY, "", true, true);
        UploadQueue queue = queue(off);
        queue.add(screenshot("old1.png", 1), Instant.now(), null, true);
        queue.add(screenshot("old2.png", 2), Instant.now(), null, true);
        assertTrue(queue.add(screenshot("new1.png", 3), Instant.now(), null, false));
        assertTrue(queue.add(folder.resolve("new2.png"), Instant.now(), null, false));
        screenshot("new2.png", 4);
        assertFalse(queue.add(folder.resolve("old1.png"), Instant.now(), null, true));
        Thread.sleep(100);
        assertEquals(0, immich.requests.size());

        queue.applySettings(immich.settings());
        await("uploads", () -> queue.size() == 0);
        assertTrue(
            events.get(0)
                .startsWith("uploaded new1.png"));
        assertTrue(
            events.get(1)
                .startsWith("uploaded new2.png"));
        await("summary", () -> events.contains("import 2 0"));
    }

    @Test
    void connectionTestReportsProblems() throws Exception {
        assertEquals("4.0.0", new ImmichClient(immich.settings()).test().version);
        immich.permissions = Arrays.asList("asset.upload", "album.read");
        assertEquals(
            Arrays.asList("album.create", "albumAsset.create"),
            new ImmichClient(immich.settings()).test().missingPermissions);
        assertEquals(
            ImmichException.Kind.AUTH,
            assertThrows(ImmichException.class, () -> new ImmichClient(immich.settings("bad")).test()).kind);
        immich.failWith = 200; // A web page instead of the API.
        assertEquals(
            ImmichException.Kind.ADDRESS,
            assertThrows(ImmichException.class, () -> new ImmichClient(immich.settings()).test()).kind);
        immich.failWith = 301;
        assertEquals(
            ImmichException.Kind.ADDRESS,
            assertThrows(ImmichException.class, () -> new ImmichClient(immich.settings()).test()).kind);
    }

    private void uploadThroughLink(String link, int major) throws Exception {
        immich.major = major;
        Settings settings = immich.linkSettings(link);
        assertEquals("Friends", new ImmichClient(settings).test().linkAlbum);
        Path known = screenshot("known.png", 1);
        immich.assetIdByChecksum.put(ImmichClient.sha1(Files.readAllBytes(known)), "known-id");
        UploadQueue queue = queue(settings);
        queue.add(screenshot("new.png", 2), Instant.now(), "opis", false);
        queue.add(known, Instant.now(), null, false);
        await("uploads", () -> queue.size() == 0);
        assertEquals(
            2,
            immich.onlyAlbum()
                .size());
        assertTrue(
            immich.onlyAlbum()
                .contains("known-id"));
        assertTrue(
            events.get(0)
                .contains(settings.address + "/photos/asset-"));
    }

    @Test
    void uploadsThroughLink() throws Exception {
        uploadThroughLink("/share/good-share", 4);
    }

    @Test
    void uploadsThroughNamedLink() throws Exception {
        uploadThroughLink("/s/good-slug", 3);
    }

    @Test
    void uploadsThroughLinkToImmich2() throws Exception {
        uploadThroughLink("/share/good-share", 2);
    }

    @Test
    void importsThroughLink() throws Exception {
        screenshot("a.png", 1);
        screenshot("b.png", 2);
        Settings settings = immich.linkSettings("/share/good-share");
        UploadQueue queue = queue(settings);
        assertEquals(2, Importer.run(folder, settings, queue).queued);
        await("import", () -> events.contains("import 2 0"));
        assertEquals(
            2,
            immich.onlyAlbum()
                .size());
    }

    @Test
    void badOrClosedLinkPauses() throws Exception {
        assertEquals(
            ImmichException.Kind.LINK,
            assertThrows(
                ImmichException.class,
                () -> new ImmichClient(immich.linkSettings("/share/expired")).test()).kind);

        UploadQueue queue = queue(immich.linkSettings("/share/good-share"));
        queue.add(screenshot("a.png", 1), Instant.now(), null, false);
        await("upload", () -> queue.size() == 0 && events.size() == 1);
        immich.linkAllowsUpload = false;
        assertThrows(ImmichException.class, () -> new ImmichClient(immich.linkSettings("/share/good-share")).test());
        queue.add(screenshot("b.png", 2), Instant.now(), null, false);
        await("pause", () -> events.contains("paused 1 LINK"));
        assertEquals(1, queue.size());
    }

    @Test
    void recognizesLinks() {
        Settings byKey = new Settings(true, " https://a.b/share/K_e-y/photos/123 ", "", "", true, true);
        assertEquals("K_e-y", byKey.shareKey);
        assertEquals("https://a.b", byKey.serverUrl);
        assertEquals("https://a.b/share/K_e-y", byKey.address);
        assertTrue(byKey.isActive());
        Settings byName = new Settings(true, "https://a.b/s/gtnh/", "", "", true, true);
        assertEquals("gtnh", byName.shareSlug);
        assertEquals("https://a.b/s/gtnh", byName.address);
        assertFalse(new Settings(true, "a.b/share/key", "", "", true, true).hasCredentials());
        assertFalse(new Settings(true, "https://a.b", "", "", true, true).hasCredentials());
    }

    @Test
    void normalizesAddress() {
        assertEquals("https://a.b", Settings.normalizeUrl(" https://a.b/ "));
        assertEquals("http://10.0.0.2:2283", Settings.normalizeUrl("http://10.0.0.2:2283/api/"));
        assertEquals("", Settings.normalizeUrl("photos.example.com"));
        assertEquals("", Settings.normalizeUrl("ftp://a.b"));
        assertEquals("", Settings.normalizeUrl(""));
    }
}
