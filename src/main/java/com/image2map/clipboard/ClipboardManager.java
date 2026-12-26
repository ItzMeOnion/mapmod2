package com.image2map.clipboard;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.FileDialog;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Reads images from the clipboard and lets the player pick image files.
 *
 * On Windows this goes through PowerShell's System.Windows.Forms, which works reliably while
 * Minecraft is running. If that fails, or on other systems, it falls back to Java's AWT clipboard
 * and file dialog. Public methods return Results or null and never throw, so a failure can't crash the game.
 */
public final class ClipboardManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("Image2Map");

    /** Guards against absurdly large images exhausting memory. */
    private static final long MAX_PIXELS = 48_000_000L;

    /** PowerShell exit code meaning "the clipboard holds no image". */
    private static final int EXIT_NO_IMAGE = 2;

    private static final String NO_IMAGE_MESSAGE = "The clipboard has no image. Copy an image first, then paste.";

    private ClipboardManager() {
    }

    public record Result(BufferedImage image, String error) {
        public boolean ok() {
            return image != null;
        }
    }

    private record PowerShellRun(int exitCode, String stdout) {
    }

    // ---------------------------------------------------------------- clipboard

    public static Result readClipboard() {
        if (isWindows()) {
            try {
                return readClipboardWindows();
            } catch (IOException | InterruptedException e) {
                LOGGER.warn("PowerShell clipboard read failed, falling back to AWT", e);
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        return readClipboardAwt();
    }

    private static Result readClipboardWindows() throws IOException, InterruptedException {
        Path temp = Files.createTempFile("image2map-clipboard", ".png");
        try {
            String target = temp.toAbsolutePath().toString().replace("'", "''");
            String script = "Add-Type -AssemblyName System.Windows.Forms; "
                    + "Add-Type -AssemblyName System.Drawing; "
                    + "$img = [System.Windows.Forms.Clipboard]::GetImage(); "
                    + "if ($null -eq $img) { exit " + EXIT_NO_IMAGE + " }; "
                    + "$img.Save('" + target + "', [System.Drawing.Imaging.ImageFormat]::Png); "
                    + "exit 0";
            PowerShellRun run = runPowerShell(script);
            if (run.exitCode() == EXIT_NO_IMAGE) {
                return fail(NO_IMAGE_MESSAGE);
            }
            if (run.exitCode() != 0) {
                return fail("Windows could not read the clipboard (PowerShell exit code " + run.exitCode() + ").");
            }
            return readFile(temp);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static Result readClipboardAwt() {
        try {
            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            if (!clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) {
                return fail(NO_IMAGE_MESSAGE);
            }
            Object data = clipboard.getData(DataFlavor.imageFlavor);
            if (!(data instanceof Image image)) {
                return fail("The clipboard image could not be read.");
            }
            return accept(toBufferedImage(image));
        } catch (Exception e) {
            LOGGER.warn("AWT clipboard read failed", e);
            return fail("Clipboard access failed (" + e.getClass().getSimpleName() + "): " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- files

    public static Result readFile(Path path) {
        try {
            BufferedImage image = ImageIO.read(path.toFile());
            if (image == null) {
                return fail("Unsupported file. Choose a PNG or JPEG image.");
            }
            return accept(image);
        } catch (Exception e) {
            return fail("Could not open the file (" + e.getClass().getSimpleName() + "): " + e.getMessage());
        }
    }

    /** Opens a file picker filtered to PNG and JPEG. Returns null if the player cancels. */
    public static Path chooseFile() {
        if (isWindows()) {
            try {
                return chooseFileWindows();
            } catch (IOException | InterruptedException e) {
                LOGGER.warn("PowerShell file picker failed, falling back to AWT", e);
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        return chooseFileAwt();
    }

    private static Path chooseFileWindows() throws IOException, InterruptedException {
        // The hidden TopMost form keeps the picker in front of the game window.
        String script = "[Console]::OutputEncoding = [System.Text.Encoding]::UTF8; "
                + "Add-Type -AssemblyName System.Windows.Forms; "
                + "$owner = New-Object System.Windows.Forms.Form; "
                + "$owner.TopMost = $true; "
                + "$owner.ShowInTaskbar = $false; "
                + "$owner.StartPosition = 'CenterScreen'; "
                + "$d = New-Object System.Windows.Forms.OpenFileDialog; "
                + "$d.Title = 'Choose an image for Image2Map'; "
                + "$d.Filter = 'Images (*.png;*.jpg;*.jpeg)|*.png;*.jpg;*.jpeg'; "
                + "if ($d.ShowDialog($owner) -eq [System.Windows.Forms.DialogResult]::OK) { "
                + "[Console]::Out.Write($d.FileName) }; "
                + "$owner.Dispose()";
        PowerShellRun run = runPowerShell(script);
        String selected = run.stdout().trim();
        if (selected.isEmpty()) {
            return null;
        }
        return Path.of(selected);
    }

    private static Path chooseFileAwt() {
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

    // ---------------------------------------------------------------- helpers

    private static PowerShellRun runPowerShell(String script) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-STA",
                "-ExecutionPolicy", "Bypass", "-Command", script);
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new PowerShellRun(exitCode, stdout);
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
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
