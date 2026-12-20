package immichscreenshots.client;

import java.io.File;

import net.minecraftforge.common.config.Configuration;

import immichscreenshots.core.Settings;

/** Keeps the settings in config/immichscreenshots.cfg. */
class SettingsFile {

    private static final String CATEGORY = Configuration.CATEGORY_GENERAL;

    private final Configuration config;
    private volatile Settings settings;

    SettingsFile(File file) {
        config = new Configuration(file);
        settings = new Settings(
            config.get(CATEGORY, "enabled", true, "Upload new screenshots automatically")
                .getBoolean(),
            config
                .get(
                    CATEGORY,
                    "serverUrl",
                    "",
                    "Address of Immich, or a whole shared album link. Keep such a link secret")
                .getString(),
            config.get(CATEGORY, "apiKey", "", "Immich API key. Keep it secret: do not share this file")
                .getString(),
            config.get(CATEGORY, "album", Settings.DEFAULT_ALBUM, "Album for screenshots, created when missing")
                .getString(),
            config.get(CATEGORY, "describe", true, "Put the world, position and biome in the photo description")
                .getBoolean(),
            config.get(CATEGORY, "chatMessages", true, "Show a chat message with a link after each upload")
                .getBoolean());
        if (config.hasChanged()) config.save();
    }

    Settings get() {
        return settings;
    }

    void save(Settings changed) {
        settings = changed;
        config.getCategory(CATEGORY)
            .get("enabled")
            .set(changed.enabled);
        config.getCategory(CATEGORY)
            .get("serverUrl")
            .set(changed.address);
        config.getCategory(CATEGORY)
            .get("apiKey")
            .set(changed.apiKey);
        config.getCategory(CATEGORY)
            .get("album")
            .set(changed.album);
        config.getCategory(CATEGORY)
            .get("describe")
            .set(changed.describe);
        config.getCategory(CATEGORY)
            .get("chatMessages")
            .set(changed.chatMessages);
        config.save();
    }
}
