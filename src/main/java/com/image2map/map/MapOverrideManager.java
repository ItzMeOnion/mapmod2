package com.image2map.map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.image2map.config.ConfigManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.MapIdComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.map.MapState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Client-side map overrides.
 *
 * IMPORTANT: this writes into the client's copy of a map's colour data only. The server owns the real
 * map data. Other players never see the change, and the server's next map update for that ID replaces
 * it. The override is re-applied automatically while it is in place and can be removed at any time,
 * which restores the colours the client held before the override was applied.
 */
public final class MapOverrideManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("Image2Map");
    private static final Gson GSON = new GsonBuilder().create();
    private static final Type STORE_TYPE = new TypeToken<Map<String, String[]>>() { }.getType();
    private static final int MAP_BYTES = 128 * 128;

    private static final Map<Integer, Override> OVERRIDES = new TreeMap<>();

    private MapOverrideManager() {
    }

    /** original = colours before the override, applied = colours the override writes. */
    public record Override(byte[] original, byte[] applied) {
    }

    public record Result(boolean ok, String message) {
    }

    private static Path storeFile() {
        return ConfigManager.configDir().resolve("overrides.json");
    }

    public static void load() {
        Path file = storeFile();
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            Map<String, String[]> stored = GSON.fromJson(reader, STORE_TYPE);
            if (stored == null) {
                return;
            }
            Base64.Decoder decoder = Base64.getDecoder();
            for (Map.Entry<String, String[]> entry : stored.entrySet()) {
                String[] pair = entry.getValue();
                if (pair == null || pair.length != 2) {
                    continue;
                }
                OVERRIDES.put(Integer.parseInt(entry.getKey()),
                        new Override(decoder.decode(pair[0]), decoder.decode(pair[1])));
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read map overrides", e);
        }
    }

    public static void save() {
        Base64.Encoder encoder = Base64.getEncoder();
        Map<String, String[]> stored = new TreeMap<>();
        for (Map.Entry<Integer, Override> entry : OVERRIDES.entrySet()) {
            stored.put(String.valueOf(entry.getKey()), new String[]{
                    encoder.encodeToString(entry.getValue().original()),
                    encoder.encodeToString(entry.getValue().applied())
            });
        }
        try {
            Files.createDirectories(ConfigManager.configDir());
            try (Writer writer = Files.newBufferedWriter(storeFile())) {
                GSON.toJson(stored, STORE_TYPE, writer);
            }
        } catch (IOException e) {
            LOGGER.warn("Could not save map overrides", e);
        }
    }

    public static boolean has(int mapId) {
        return OVERRIDES.containsKey(mapId);
    }

    public static Set<Integer> ids() {
        return OVERRIDES.keySet();
    }

    /** The map ID of the filled map in the player's hand, if any. */
    public static Optional<Integer> heldMapId(MinecraftClient client) {
        ItemStack stack = heldFilledMap(client);
        if (stack == null) {
            return Optional.empty();
        }
        MapIdComponent id = stack.get(DataComponentTypes.MAP_ID);
        return id == null ? Optional.empty() : Optional.of(id.id());
    }

    /** Writes the converted colours into the held map if its ID matches the selected ID. */
    public static Result applyToHeldMap(MinecraftClient client, int selectedId, byte[] colors) {
        if (client.player == null || client.world == null) {
            return new Result(false, "You are not in a world.");
        }
        if (colors == null || colors.length != MAP_BYTES) {
            return new Result(false, "Convert an image before applying it.");
        }
        Optional<Integer> held = heldMapId(client);
        if (held.isEmpty()) {
            return new Result(false, "Hold a filled map in your main hand first.");
        }
        if (held.get() != selectedId) {
            return new Result(false, "The held map is #" + held.get() + ", not #" + selectedId
                    + ". Select #" + held.get() + " or hold map #" + selectedId + ".");
        }
        MapState state = mapState(client, selectedId);
        if (state == null || state.colors.length != MAP_BYTES) {
            return new Result(false, "Map #" + selectedId + " has no loaded data yet. Look at it for a moment and retry.");
        }

        byte[] original = OVERRIDES.containsKey(selectedId)
                ? OVERRIDES.get(selectedId).original()
                : state.colors.clone();
        OVERRIDES.put(selectedId, new Override(original, colors.clone()));
        writeColours(state, colors);
        save();
        return new Result(true, "Local override applied to map #" + selectedId
                + ". Only your client shows it; the server's data is unchanged.");
    }

    /** Removes an override and restores the colours the client had before it. */
    public static Result remove(MinecraftClient client, int mapId) {
        Override override = OVERRIDES.remove(mapId);
        if (override == null) {
            return new Result(false, "Map #" + mapId + " has no override.");
        }
        MapState state = mapState(client, mapId);
        if (state != null && state.colors.length == MAP_BYTES) {
            writeColours(state, override.original());
        }
        save();
        return new Result(true, "Override removed from map #" + mapId + ".");
    }

    public static Result clearAll(MinecraftClient client) {
        int count = OVERRIDES.size();
        for (int id : Set.copyOf(OVERRIDES.keySet())) {
            remove(client, id);
        }
        return new Result(true, "Removed " + count + " local override" + (count == 1 ? "" : "s") + ".");
    }

    /** Re-applies overrides that the server or a map refresh has overwritten. Called periodically. */
    public static void enforce(MinecraftClient client) {
        if (OVERRIDES.isEmpty() || client.world == null) {
            return;
        }
        for (Map.Entry<Integer, Override> entry : OVERRIDES.entrySet()) {
            MapState state = mapState(client, entry.getKey());
            if (state == null || state.colors.length != MAP_BYTES) {
                continue;
            }
            if (!Arrays.equals(state.colors, entry.getValue().applied())) {
                writeColours(state, entry.getValue().applied());
            }
        }
    }

    private static ItemStack heldFilledMap(MinecraftClient client) {
        if (client.player == null) {
            return null;
        }
        ItemStack main = client.player.getMainHandStack();
        if (main.isOf(Items.FILLED_MAP)) {
            return main;
        }
        ItemStack off = client.player.getOffHandStack();
        if (off.isOf(Items.FILLED_MAP)) {
            return off;
        }
        return null;
    }

    private static MapState mapState(MinecraftClient client, int mapId) {
        if (client.world == null) {
            return null;
        }
        return client.world.getMapState(new MapIdComponent(mapId));
    }

    private static void writeColours(MapState state, byte[] colours) {
        System.arraycopy(colours, 0, state.colors, 0, MAP_BYTES);
        state.markDirty();
    }
}
