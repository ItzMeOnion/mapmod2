package com.image2map.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads and saves Image2Map settings as JSON in the game's config folder.
 * All values are persisted between launches.
 */
public final class ConfigManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("Image2Map");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Settings settings = new Settings();

    private ConfigManager() {
    }

    /** Folder that holds settings, the remembered image and map overrides. */
    public static Path configDir() {
        return FabricLoader.getInstance().getConfigDir().resolve("image2map");
    }

    public static Settings get() {
        return settings;
    }

    public static void load() {
        Path file = configDir().resolve("settings.json");
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            Settings loaded = GSON.fromJson(reader, Settings.class);
            if (loaded != null) {
                settings = loaded;
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read Image2Map settings, using defaults", e);
        }
    }

    public static void save() {
        try {
            Files.createDirectories(configDir());
            try (Writer writer = Files.newBufferedWriter(configDir().resolve("settings.json"))) {
                GSON.toJson(settings, writer);
            }
        } catch (IOException e) {
            LOGGER.warn("Could not save Image2Map settings", e);
        }
    }

    public static void resetToDefaults() {
        settings = new Settings();
        save();
    }

    /** Plain data holder. Field defaults apply to any value missing from the file. */
    public static final class Settings {
        public String lastMapId = "";
        public List<String> recentMapIds = new ArrayList<>();
        public boolean rememberImage = true;
        public boolean confirmOverride = true;

        public String scaleMode = "FIT";
        public int target = 128;
        public int pixelation = 1;
        public int imageScale = 100;
        public int offsetX = 0;
        public int offsetY = 0;
        public int brightness = 0;
        public int contrast = 0;
        public int saturation = 0;
        public boolean dithering = true;
        public String palette = "ALL";
    }
}
