package com.image2map.clipboard;

import javax.imageio.ImageIO;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.FileDialog;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Reads images from the Windows clipboard (and from files as a backup).
 * Every method returns a Result instead of throwing, so a clipboard failure never crashes the game.
 */
public final class ClipboardManager {
    /** Guards against absurdly large images exhausting memory. */
    private static final long MAX_PIXELS = 48_000_000L;

    private ClipboardManager() {
    }

    public record Result(BufferedImage image, String error) {
        public boolean ok() {
            return image != null;
        }
    }

    public static Result readClipboard() {
        try {
            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            if (!clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) {
                return fail("The clipboard has no image. Copy an image first, then paste.");
            }
            Object data = clipboard.getData(DataFlavor.imageFlavor);
            if (!(data instanceof Image image)) {
                return fail("The clipboard image could not be read.");
            }
            return accept(toBufferedImage(image));
        } catch (Exception e) {
            return fail("Clipboard access failed: " + e.getMessage());
        }
    }

    public static Result readFile(Path path) {
        try {
            BufferedImage image = ImageIO.read(path.toFile());
            if (image == null) {
                return fail("Unsupported file. Choose a PNG or JPEG image.");
            }
            return accept(image);
        } catch (Exception e) {
            return fail("Could not open the file: " + e.getMessage());
        }
    }

    /** Opens a native file picker filtered to PNG and JPEG. Returns null if cancelled. */
    public static Path chooseFile() {
        FileDialog dialog = new FileDialog((Frame) null, "Choose an image for Image2Map", FileDialog.LOAD);
        try {
            dialog.setFilenameFilter((dir, name) -> {
                String lower = name.toLowerCase(Locale.ROOT);
                return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg");
            });
            dialog.setVisible(true);
            if (dialog.getFile() == null || dialog.getDirectory() == null) {
                return null;
            }
            return new File(dialog.getDirectory(), dialog.getFile()).toPath();
        } finally {
            dialog.dispose();
        }
    }

    private static Result accept(BufferedImage image) {
        long pixels = (long) image.getWidth() * image.getHeight();
        if (pixels <= 0) {
            image.flush();
            return fail("The image is empty.");
        }
        if (pixels > MAX_PIXELS) {
            image.flush();
            return fail("The image is too large. Use an image under about 48 megapixels.");
        }
        return new Result(image, null);
    }

    private static Result fail(String message) {
        return new Result(null, message);
    }

    private static BufferedImage toBufferedImage(Image source) {
        int width = source.getWidth(null);
        int height = source.getHeight(null);
        if (width <= 0 || height <= 0) {
            throw new IllegalStateException("image size unknown");
        }
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
