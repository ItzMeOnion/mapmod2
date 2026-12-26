package com.image2map.image;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * Turns an arbitrary source image into a 128x128 ARGB grid, applying scaling, positioning,
 * block pixelation and colour adjustments. Palette quantisation happens afterwards in
 * {@link MapColorConverter}.
 */
public final class ImageProcessor {
    public static final int MAP_SIZE = 128;

    private ImageProcessor() {
    }

    public static int[] render(BufferedImage src, ConversionSettings s) {
        int t = s.target();
        int sw = src.getWidth();
        int sh = src.getHeight();
        double zoom = s.imageScale() / 100.0;

        double dw;
        double dh;
        switch (s.scaleMode()) {
            case STRETCH -> {
                dw = t * zoom;
                dh = t * zoom;
            }
            case FILL -> {
                double k = Math.max((double) t / sw, (double) t / sh) * zoom;
                dw = sw * k;
                dh = sh * k;
            }
            default -> {
                double k = Math.min((double) t / sw, (double) t / sh) * zoom;
                dw = sw * k;
                dh = sh * k;
            }
        }
        double x = (t - dw) / 2.0 + s.offsetX() / 100.0 * t;
        double y = (t - dh) / 2.0 + s.offsetY() / 100.0 * t;

        BufferedImage prepared = halve(src, dw, dh);
        int[] cell;
        try {
            BufferedImage canvas = new BufferedImage(t, t, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = canvas.createGraphics();
            try {
                applyQualityHints(g);
                g.drawImage(prepared,
                        (int) Math.round(x), (int) Math.round(y),
                        Math.max(1, (int) Math.round(dw)), Math.max(1, (int) Math.round(dh)), null);
            } finally {
                g.dispose();
            }
            cell = canvas.getRGB(0, 0, t, t, null, 0, t);
            canvas.flush();
        } finally {
            if (prepared != src) {
                prepared.flush();
            }
        }

        adjustColours(cell, s.brightness(), s.contrast(), s.saturation());
        pixelate(cell, t, s.pixelation());
        return upscaleNearest(cell, t);
    }

    /** Fits the image inside a square of maxSide pixels, used for the "Original" preview. */
    public static BufferedImage thumbnail(BufferedImage src, int maxSide) {
        double k = Math.min(1.0, (double) maxSide / Math.max(src.getWidth(), src.getHeight()));
        int tw = Math.max(1, (int) Math.round(src.getWidth() * k));
        int th = Math.max(1, (int) Math.round(src.getHeight() * k));
        BufferedImage prepared = halve(src, tw, th);
        BufferedImage out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            applyQualityHints(g);
            g.drawImage(prepared, 0, 0, tw, th, null);
        } finally {
            g.dispose();
            if (prepared != src) {
                prepared.flush();
            }
        }
        return out;
    }

    /** Halves the image repeatedly while it stays larger than the target, to avoid aliasing. */
    private static BufferedImage halve(BufferedImage src, double targetW, double targetH) {
        BufferedImage cur = src;
        boolean owned = false;
        while (cur.getWidth() >= 8 && cur.getHeight() >= 8
                && cur.getWidth() / 2.0 >= targetW && cur.getHeight() / 2.0 >= targetH) {
            int nw = cur.getWidth() / 2;
            int nh = cur.getHeight() / 2;
            BufferedImage next = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = next.createGraphics();
            try {
                applyQualityHints(g);
                g.drawImage(cur, 0, 0, nw, nh, null);
            } finally {
                g.dispose();
            }
            if (owned) {
                cur.flush();
            }
            cur = next;
            owned = true;
        }
        return cur;
    }

    private static void applyQualityHints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    }

    private static void adjustColours(int[] pixels, int brightness, int contrast, int saturation) {
        if (brightness == 0 && contrast == 0 && saturation == 0) {
            return;
        }
        double bright = brightness * 2.55;
        double c = contrast * 2.55;
        double contrastFactor = 259.0 * (c + 255.0) / (255.0 * (259.0 - c));
        double satFactor = 1.0 + saturation / 100.0;

        for (int i = 0; i < pixels.length; i++) {
            int argb = pixels[i];
            int a = argb >>> 24;
            if (a == 0) {
                continue;
            }
            double r = ((argb >> 16) & 0xFF) + bright;
            double g = ((argb >> 8) & 0xFF) + bright;
            double b = (argb & 0xFF) + bright;

            r = contrastFactor * (r - 128) + 128;
            g = contrastFactor * (g - 128) + 128;
            b = contrastFactor * (b - 128) + 128;

            double luma = 0.299 * r + 0.587 * g + 0.114 * b;
            r = luma + (r - luma) * satFactor;
            g = luma + (g - luma) * satFactor;
            b = luma + (b - luma) * satFactor;

            pixels[i] = (a << 24) | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
        }
    }

    /** Averages each block of size x size cells. Colour is averaged over visible pixels only. */
    private static void pixelate(int[] cells, int t, int block) {
        if (block <= 1) {
            return;
        }
        for (int by = 0; by < t; by += block) {
            for (int bx = 0; bx < t; bx += block) {
                int ex = Math.min(t, bx + block);
                int ey = Math.min(t, by + block);
                long alphaSum = 0;
                long r = 0;
                long g = 0;
                long b = 0;
                long visible = 0;
                int count = 0;
                for (int y = by; y < ey; y++) {
                    for (int x = bx; x < ex; x++) {
                        int c = cells[y * t + x];
                        int a = c >>> 24;
                        alphaSum += a;
                        count++;
                        if (a > 0) {
                            r += (c >> 16) & 0xFF;
                            g += (c >> 8) & 0xFF;
                            b += c & 0xFF;
                            visible++;
                        }
                    }
                }
                int avg = 0;
                if (visible > 0) {
                    int avgA = (int) (alphaSum / count);
                    avg = (avgA << 24)
                            | ((int) (r / visible) << 16)
                            | ((int) (g / visible) << 8)
                            | (int) (b / visible);
                }
                for (int y = by; y < ey; y++) {
                    for (int x = bx; x < ex; x++) {
                        cells[y * t + x] = avg;
                    }
                }
            }
        }
    }

    private static int[] upscaleNearest(int[] cells, int t) {
        int[] out = new int[MAP_SIZE * MAP_SIZE];
        for (int y = 0; y < MAP_SIZE; y++) {
            int sy = y * t / MAP_SIZE;
            for (int x = 0; x < MAP_SIZE; x++) {
                int sx = x * t / MAP_SIZE;
                out[y * MAP_SIZE + x] = cells[sy * t + sx];
            }
        }
        return out;
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }
}
