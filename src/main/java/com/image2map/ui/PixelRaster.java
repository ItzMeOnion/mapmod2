package com.image2map.ui;

import net.minecraft.client.gui.DrawContext;

import java.util.Arrays;

/**
 * Pixel grid drawn with rectangle fills. Horizontal runs of identical colour are merged,
 * which keeps the number of draw calls low for pixel art. Computed once per image.
 */
public final class PixelRaster {
    private final int width;
    private final int height;
    /** Quadruples of: x, y, run length, ARGB colour. */
    private final int[] runs;

    public PixelRaster(int width, int height, int[] argb) {
        this.width = width;
        this.height = height;
        int[] buffer = new int[width * height * 4];
        int n = 0;
        for (int y = 0; y < height; y++) {
            int row = y * width;
            int x = 0;
            while (x < width) {
                int colour = argb[row + x];
                if ((colour >>> 24) == 0) {
                    x++;
                    continue;
                }
                int start = x;
                x++;
                while (x < width && argb[row + x] == colour) {
                    x++;
                }
                buffer[n++] = start;
                buffer[n++] = y;
                buffer[n++] = x - start;
                buffer[n++] = colour;
            }
        }
        this.runs = Arrays.copyOf(buffer, n);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** Draws the grid with its top-left corner at (originX, originY) and each pixel px screen units wide. */
    public void draw(DrawContext context, double originX, double originY, double px) {
        for (int i = 0; i < runs.length; i += 4) {
            int x0 = (int) Math.round(originX + runs[i] * px);
            int x1 = (int) Math.round(originX + (runs[i] + runs[i + 2]) * px);
            int y0 = (int) Math.round(originY + runs[i + 1] * px);
            int y1 = (int) Math.round(originY + (runs[i + 1] + 1) * px);
            if (x1 > x0 && y1 > y0) {
                context.fill(x0, y0, x1, y1, runs[i + 3]);
            }
        }
    }
}
