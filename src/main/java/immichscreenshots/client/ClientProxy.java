package immichscreenshots.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.client.Minecraft;
import net.minecraft.event.ClickEvent;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraftforge.client.ClientCommandHandler;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import immichscreenshots.ImmichScreenshots;
import immichscreenshots.core.ImmichException;
import immichscreenshots.core.Importer;
import immichscreenshots.core.Settings;
import immichscreenshots.core.UploadQueue;

/** Ties the pieces together on the client. */
public class ClientProxy extends ImmichScreenshots.Proxy implements UploadQueue.Listener {

    static final Logger LOG = LogManager.getLogger(ImmichScreenshots.MODID);

    private static ClientProxy instance;

    private final Queue<Runnable> mainThreadTasks = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean importing = new AtomicBoolean();
    private SettingsFile settingsFile;
    private UploadQueue queue;
    private Path screenshots;
    private boolean setupHintShown;

    static ClientProxy get() {
        return instance;
    }

    @Override
    public void preInit(FMLPreInitializationEvent event) {
        instance = this;
        Path gameFolder = Minecraft.getMinecraft().mcDataDir.toPath()
            .toAbsolutePath()
            .normalize();
        screenshots = gameFolder.resolve("screenshots");
        settingsFile = new SettingsFile(event.getSuggestedConfigurationFile());
        queue = new UploadQueue(
            gameFolder.resolve(ImmichScreenshots.MODID)
                .resolve("queue.json"),
            settings(),
            this);

        FMLCommonHandler.instance()
            .bus()
            .register(this);
        ClientCommandHandler.instance.registerCommand(new ImmichCommand());
        queue.start();
        try {
            Files.createDirectories(screenshots);
            new ScreenshotWatcher(screenshots, this).start();
        } catch (IOException e) {
            LOG.error("Cannot watch the screenshots folder; new screenshots will not be uploaded", e);
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Runnable task;
        while ((task = mainThreadTasks.poll()) != null) task.run();
    }

    void onMainThread(Runnable task) {
        mainThreadTasks.add(task);
    }

    Settings settings() {
        return settingsFile.get();
    }

    UploadQueue queue() {
        return queue;
    }

    void saveSettings(Settings settings) {
        settingsFile.save(settings);
        queue.applySettings(settings);
    }

    void openSettings() {
        // Deferred, because the chat screen closes itself right after running a command.
        onMainThread(
            () -> Minecraft.getMinecraft()
                .displayGuiScreen(new GuiImmichSettings(null)));
    }

    /** Main thread only. */
    void hintAtSetup() {
        if (setupHintShown) return;
        setupHintShown = true;
        chat(EnumChatFormatting.YELLOW, "not_configured");
    }

    void startImport() {
        Settings settings = settings();
        if (!settings.isActive()) {
            chat(EnumChatFormatting.RED, settings.hasCredentials() ? "disabled" : "not_configured");
            return;
        }
        if (!importing.compareAndSet(false, true)) return;
        chat(EnumChatFormatting.GRAY, "import.started");
        Thread thread = new Thread(() -> {
            try {
                Importer.Result result = Importer.run(screenshots, settings, queue);
                chat(EnumChatFormatting.GRAY, "import.scanned", result.queued, result.alreadyThere, result.trashed);
            } catch (IOException e) {
                LOG.warn("Import failed: {}", e.toString());
                chat(EnumChatFormatting.RED, "import.error", describe(e));
            } catch (RuntimeException e) {
                LOG.error("Import failed", e);
                chat(EnumChatFormatting.RED, "import.error", e.toString());
            } finally {
                importing.set(false);
            }
        }, "Immich import");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void uploaded(String fileName, String url) {
        if (!settings().chatMessages) return;
        ChatComponentTranslation link = new ChatComponentTranslation(key("open"));
        link.getChatStyle()
            .setColor(EnumChatFormatting.AQUA)
            .setUnderlined(true)
            .setChatClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url));
        chat(EnumChatFormatting.GREEN, "uploaded", link);
    }

    @Override
    public void rejected(String fileName, String reason) {
        chat(EnumChatFormatting.RED, "rejected", fileName, reason);
    }

    @Override
    public void waiting(int queued, String reason) {
        chat(EnumChatFormatting.YELLOW, "waiting", queued, reason);
    }

    @Override
    public void paused(int queued, ImmichException reason) {
        chat(EnumChatFormatting.RED, "paused", queued, describe(reason));
    }

    @Override
    public void importFinished(int sent, int failed) {
        chat(EnumChatFormatting.GREEN, "import.finished", sent, failed);
    }

    /** Explains an error in the player's language. */
    static IChatComponent describe(IOException error) {
        if (error instanceof ImmichException) {
            ImmichException.Kind kind = ((ImmichException) error).kind;
            if (kind.needsUser()) {
                return new ChatComponentTranslation(key("error." + kind.name()), error.getMessage());
            }
            return new ChatComponentTranslation(key("error.server"), error.getMessage());
        }
        return new ChatComponentTranslation(key("error.unreachable"), error.toString());
    }

    static String key(String name) {
        return ImmichScreenshots.MODID + "." + name;
    }

    /** Callable from any thread. Outside a world there is no chat, so the log has to do. */
    void chat(EnumChatFormatting color, String name, Object... args) {
        onMainThread(() -> {
            ChatComponentTranslation message = new ChatComponentTranslation(key(name), args);
            message.getChatStyle()
                .setColor(color);
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.thePlayer != null) mc.thePlayer.addChatMessage(message);
            else LOG.info(message.getUnformattedText());
        });
    }
}
