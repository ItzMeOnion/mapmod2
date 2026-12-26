package com.image2map.image;

import com.image2map.image.ConversionSettings.PaletteMode;
import net.minecraft.block.MapColor;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Quantises a 128x128 ARGB image to the exact colours a Minecraft map can display.
 * Each map pixel is one byte: (MapColor.id * 4) + brightness index.
 * Byte value 0 means "no colour" (transparent).
 */
public final class MapColorConverter {
    private static final int SIZE = ImageProcessor.MAP_SIZE;
    private static final Map<PaletteMode, Palette> CACHE = new EnumMap<>(PaletteMode.class);

    private MapColorConverter() {
    }

    public record Converted(byte[] colors, int[] argb, int distinctColors) {
    }

    private record Palette(byte[] ids, int[] rgb) {
    }

    public static Converted convert(int[] argb, boolean dither, PaletteMode mode) {
        Palette palette = CACHE.computeIfAbsent(mode, MapColorConverter::buildPalette);
        int n = SIZE * SIZE;
        byte[] colors = new byte[n];
        int[] out = new int[n];
        boolean[] used = new boolean[256];

        float[] r = new float[n];
        float[] g = new float[n];
        float[] b = new float[n];
        for (int i = 0; i < n; i++) {
            r[i] = (argb[i] >> 16) & 0xFF;
            g[i] = (argb[i] >> 8) & 0xFF;
            b[i] = argb[i] & 0xFF;
        }

        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int i = y * SIZE + x;
                if ((argb[i] >>> 24) < 128) {
                    colors[i] = 0;
                    out[i] = 0;
                    continue;
                }
                int pr = clamp(r[i]);
                int pg = clamp(g[i]);
                int pb = clamp(b[i]);
                int idx = nearest(palette, pr, pg, pb);
                int rgb = palette.rgb[idx];
                colors[i] = palette.ids[idx];
                used[palette.ids[idx] & 0xFF] = true;
                out[i] = 0xFF000000 | rgb;

                if (dither) {
                    float er = pr - ((rgb >> 16) & 0xFF);
                    float eg = pg - ((rgb >> 8) & 0xFF);
                    float eb = pb - (rgb & 0xFF);
                    diffuse(r, g, b, x, y, er, eg, eb);
                }
            }
        }

        int distinct = 0;
        for (boolean u : used) {
            if (u) {
                distinct++;
            }
        }
        return new Converted(colors, out, distinct);
    }

    /** Floyd-Steinberg error diffusion. Transparent pixels never receive error. */
    private static void diffuse(float[] r, float[] g, float[] b, int x, int y, float er, float eg, float eb) {
        spread(r, g, b, x + 1, y, 7f / 16f, er, eg, eb);
        spread(r, g, b, x - 1, y + 1, 3f / 16f, er, eg, eb);
        spread(r, g, b, x, y + 1, 5f / 16f, er, eg, eb);
        spread(r, g, b, x + 1, y + 1, 1f / 16f, er, eg, eb);
    }

    private static void spread(float[] r, float[] g, float[] b, int x, int y, float k,
                               float er, float eg, float eb) {
        if (x < 0 || x >= SIZE || y < 0 || y >= SIZE) {
            return;
        }
        int i = y * SIZE + x;
        r[i] += er * k;
        g[i] += eg * k;
        b[i] += eb * k;
    }

    private static Palette buildPalette(PaletteMode mode) {
        List<Byte> ids = new ArrayList<>();
        List<Integer> rgbs = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (MapColor color : allMapColors()) {
            if (color == null || color.id == 0 || !seen.add(color.id)) {
                continue;
            }
            for (MapColor.Brightness brightness : MapColor.Brightness.values()) {
                if (!mode.allows(brightness)) {
                    continue;
                }
                ids.add((byte) (color.id * 4 + brightness.ordinal()));
                rgbs.add(color.getRenderColor(brightness) & 0xFFFFFF);
            }
        }
        byte[] idArray = new byte[ids.size()];
        int[] rgbArray = new int[rgbs.size()];
        for (int i = 0; i < idArray.length; i++) {
            idArray[i] = ids.get(i);
            rgbArray[i] = rgbs.get(i);
        }
        return new Palette(idArray, rgbArray);
    }

    /**
     * Collects every public static MapColor constant. Reading the constants through reflection
     * avoids depending on the name of the private COLORS array, which differs between mappings.
     */
    private static List<MapColor> allMapColors() {
        List<MapColor> colors = new ArrayList<>();
        for (Field field : MapColor.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == MapColor.class) {
                try {
                    colors.add((MapColor) field.get(null));
                } catch (IllegalAccessException e) {
                    // Not expected for public fields; skip the entry.
                }
            }
        }
        return colors;
    }

    /** Redmean colour distance, a perceptually better match than plain RGB distance. */
    private static int nearest(Palette palette, int r, int g, int b) {
        int best = 0;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < palette.rgb.length; i++) {
            int c = palette.rgb[i];
            int pr = (c >> 16) & 0xFF;
            int pg = (c >> 8) & 0xFF;
            int pb = c & 0xFF;
            double rm = (r + pr) * 0.5;
            double dr = r - pr;
            double dg = g - pg;
            double db = b - pb;
            double d = (2 + rm / 256.0) * dr * dr + 4 * dg * dg + (2 + (255 - rm) / 256.0) * db * db;
            if (d < bestDistance) {
                bestDistance = d;
                best = i;
            }
        }
        return best;
    }

    private static int clamp(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }
}
