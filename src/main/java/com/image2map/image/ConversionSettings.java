package com.image2map.image;

import com.image2map.config.ConfigManager.Settings;
import net.minecraft.block.MapColor;

/** Immutable snapshot of every setting that affects the converted map image. */
public record ConversionSettings(
        ScaleMode scaleMode,
        int target,
        int pixelation,
        int imageScale,
        int brightness,
        int contrast,
        int saturation,
        int offsetX,
        int offsetY,
        boolean dithering,
        PaletteMode palette
) {
    public static ConversionSettings from(Settings s) {
        return new ConversionSettings(
                ScaleMode.parse(s.scaleMode),
                s.target,
                s.pixelation,
                s.imageScale,
                s.brightness,
                s.contrast,
                s.saturation,
                s.offsetX,
                s.offsetY,
                s.dithering,
                PaletteMode.parse(s.palette)
        );
    }

    public enum ScaleMode {
        FIT("Fit"),
        FILL("Fill (crop)"),
        STRETCH("Stretch");

        public final String label;

        ScaleMode(String label) {
            this.label = label;
        }

        public ScaleMode next() {
            return values()[(ordinal() + 1) % values().length];
        }

        public static ScaleMode parse(String name) {
            try {
                return valueOf(name);
            } catch (RuntimeException e) {
                return FIT;
            }
        }
    }

    /** Which map shades the converter may use. */
    public enum PaletteMode {
        ALL("All shades"),
        BRIGHT("Bright shades"),
        BASE("Base shades");

        public final String label;

        PaletteMode(String label) {
            this.label = label;
        }

        public PaletteMode next() {
            return values()[(ordinal() + 1) % values().length];
        }

        public boolean allows(MapColor.Brightness brightness) {
            return switch (this) {
                case ALL -> true;
                case BRIGHT -> brightness == MapColor.Brightness.NORMAL || brightness == MapColor.Brightness.HIGH;
                case BASE -> brightness == MapColor.Brightness.NORMAL;
            };
        }

        public static PaletteMode parse(String name) {
            try {
                return valueOf(name);
            } catch (RuntimeException e) {
                return ALL;
            }
        }
    }
}
