package com.image2map.ui;

import com.image2map.clipboard.ClipboardManager;
import com.image2map.config.ConfigManager;
import com.image2map.config.ConfigManager.Settings;
import com.image2map.image.ConversionSettings;
import com.image2map.image.ConversionSettings.PaletteMode;
import com.image2map.image.ConversionSettings.ScaleMode;
import com.image2map.image.ImageProcessor;
import com.image2map.image.MapColorConverter;
import com.image2map.image.MapColorConverter.Converted;
import com.image2map.map.MapOverrideManager;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The Image2Map editor. Pages: Dashboard, Image Editor, Map Manager, Settings and About.
 *
 * Preview rendering uses rectangle fills only, so it works on any 1.21.11 GUI. The map shown here is
 * the exact palette colours a map can display, not a plain RGB resize.
 */
public final class Image2MapScreen extends Screen {
    private static final Logger LOGGER = LoggerFactory.getLogger("Image2Map");

    private static final int MAP_SIZE = ImageProcessor.MAP_SIZE;
    private static final int SIDEBAR_W = 150;
    private static final int RIGHT_W = 212;
    private static final int TOP_H = 34;
    private static final int BOTTOM_H = 44;
    private static final int NAV_Y = 64;
    private static final int MAX_RECENT = 6;
    private static final int[] TARGETS = {32, 64, 128};

    private static final int C_BG = 0xFF0C0E13;
    private static final int C_SIDEBAR = 0xFF13161E;
    private static final int C_PANEL = 0xFF181C26;
    private static final int C_EDGE = 0xFF2A3042;
    private static final int C_CHECK_A = 0xFF2B2F3B;
    private static final int C_CHECK_B = 0xFF222632;
    private static final int C_ACCENT = 0xFF7C5CFF;
    private static final int C_TEXT = 0xFFE8EAF2;
    private static final int C_MUTED = 0xFF8A90A3;
    private static final int C_GOOD = 0xFF4ADE80;
    private static final int C_BAD = 0xFFF87171;

    private enum Page {
        DASHBOARD("Dashboard"),
        EDITOR("Image Editor"),
        MAPS("Map Manager"),
        SETTINGS("Settings"),
        ABOUT("About");

        final String label;

        Page(String label) {
            this.label = label;
        }
    }

    private enum ViewMode {
        SPLIT("Split"),
        MAP("Map"),
        ORIGINAL("Original");

        final String label;

        ViewMode(String label) {
            this.label = label;
        }

        ViewMode next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /** One labelled setting row on the right panel. The value is read every frame. */
    private record Row(String label, Supplier<String> value) {
    }

    // Session state survives closing and reopening the screen.
    private static boolean sessionStarted;
    private static Page page = Page.EDITOR;
    private static ViewMode viewMode = ViewMode.SPLIT;
    private static int mapZoom = 100;
    private static BufferedImage source;
    private static String sourceInfo = "";
    private static PixelRaster thumbnail;
    private static Converted converted;
    private static PixelRaster mapRaster;
    private static String status = "Paste an image with Ctrl+V or the Paste button to begin.";
    private static int statusColor = C_MUTED;
    private static boolean pendingReplace;

    private final java.util.List<Row> rows = new java.util.ArrayList<>();
    private TextFieldWidget mapIdField;
    private int wsX0;
    private int wsX1;
    private int wsY0;
    private int wsY1;

    public Image2MapScreen() {
        super(Text.literal("Image2Map"));
    }

    @Override
    protected void init() {
        if (!sessionStarted) {
            sessionStarted = true;
            if (ConfigManager.get().rememberImage) {
                loadRememberedImage();
            }
        }
        rebuild();
    }

    private void rebuild() {
        clearChildren();
        rows.clear();
        layout();

        Page[] pages = Page.values();
        for (int i = 0; i < pages.length; i++) {
            Page target = pages[i];
            button(12, NAV_Y + i * 28, SIDEBAR_W - 24, 22, target.label, b -> {
                page = target;
                rebuild();
            });
        }

        switch (page) {
            case DASHBOARD -> button(wsX0, wsY0 + 190, 170, 22, "Open Image Editor", b -> {
                page = Page.EDITOR;
                rebuild();
            });
            case EDITOR -> buildEditor();
            case MAPS -> buildMaps();
            case SETTINGS -> buildSettings();
            case ABOUT -> {
            }
        }
    }

    private void layout() {
        wsX0 = SIDEBAR_W + 14;
        wsX1 = width - RIGHT_W - 14;
        wsY0 = TOP_H + 14;
        wsY1 = height - BOTTOM_H - 10;
    }

    private int rightX() {
        return width - RIGHT_W + 10;
    }

    private int rightW() {
        return RIGHT_W - 20;
    }

    private int rowY(int index) {
        return wsY0 + 110 + index * 24;
    }

    private void button(int x, int y, int w, int h, String label, ButtonWidget.PressAction action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), action).dimensions(x, y, w, h).build());
    }

    // ---------------------------------------------------------------- editor widgets

    private void buildEditor() {
        Settings s = ConfigManager.get();
        int rx = rightX();
        int rw = rightW();

        button(wsX0, wsY0, 104, 20, "Paste / Replace", b -> pasteFromClipboard());
        button(wsX0 + 110, wsY0, 84, 20, "Import File", b -> importFile());
        button(wsX0 + 200, wsY0, 72, 20, "Remove", b -> removeImage());

        int my = wsY1 - 22;
        button(wsX0, my, 24, 20, "<", b -> nudge(-5, 0));
        button(wsX0 + 28, my, 24, 20, "^", b -> nudge(0, -5));
        button(wsX0 + 56, my, 24, 20, "v", b -> nudge(0, 5));
        button(wsX0 + 84, my, 24, 20, ">", b -> nudge(5, 0));
        button(wsX0 + 112, my, 60, 20, "Centre", b -> {
            s.offsetX = 0;
            s.offsetY = 0;
            afterChange();
        });
        button(wsX1 - 186, my, 24, 20, "-", b -> mapZoom = Math.max(50, mapZoom - 25));
        button(wsX1 - 158, my, 24, 20, "+", b -> mapZoom = Math.min(400, mapZoom + 25));
        button(wsX1 - 96, my, 96, 20, "View: " + viewMode.label, b -> {
            viewMode = viewMode.next();
            rebuild();
        });

        int by = height - BOTTOM_H + 10;
        button(wsX0, by, 112, 22, "Preview Map", b -> {
            viewMode = ViewMode.MAP;
            rebuild();
        });
        button(wsX0 + 118, by, 150, 22, "Apply to Held Map", b -> applyToHeld());
        button(wsX0 + 274, by, 72, 22, "Reset", b -> resetConversion());
        button(wsX0 + 352, by, 130, 22, "Export Map Image", b -> exportMap());

        mapIdField = addDrawableChild(new TextFieldWidget(textRenderer, rx, wsY0 + 14, rw, 18, Text.literal("Map ID")));
        mapIdField.setMaxLength(10);
        mapIdField.setText(s.lastMapId);
        mapIdField.setChangedListener(text -> s.lastMapId = text);

        int count = Math.min(3, s.recentMapIds.size());
        int bw = (rw - 8) / 3;
        for (int i = 0; i < count; i++) {
            String id = s.recentMapIds.get(i);
            button(rx + i * (bw + 4), wsY0 + 50, bw, 18, id, b -> {
                mapIdField.setText(id);
                s.lastMapId = id;
            });
        }
        button(rx, wsY0 + 72, rw, 18, "Use Held Map ID", b -> useHeldId());

        addRow("Target resolution",
                () -> s.target + " x " + s.target,
                () -> s.target = cycleInt(TARGETS, s.target, -1),
                () -> s.target = cycleInt(TARGETS, s.target, 1));
        addRow("Pixelation",
                () -> "x" + s.pixelation,
                () -> s.pixelation = clamp(s.pixelation - 1, 1, 8),
                () -> s.pixelation = clamp(s.pixelation + 1, 1, 8));
        addRow("Scale mode",
                () -> ScaleMode.parse(s.scaleMode).label,
                () -> s.scaleMode = cycle(ScaleMode.parse(s.scaleMode), -1).name(),
                () -> s.scaleMode = cycle(ScaleMode.parse(s.scaleMode), 1).name());
        addRow("Image scale",
                () -> s.imageScale + "%",
                () -> s.imageScale = clamp(s.imageScale - 25, 50, 300),
                () -> s.imageScale = clamp(s.imageScale + 25, 50, 300));
        addRow("Brightness",
                () -> signed(s.brightness),
                () -> s.brightness = clamp(s.brightness - 10, -100, 100),
                () -> s.brightness = clamp(s.brightness + 10, -100, 100));
        addRow("Contrast",
                () -> signed(s.contrast),
                () -> s.contrast = clamp(s.contrast - 10, -100, 100),
                () -> s.contrast = clamp(s.contrast + 10, -100, 100));
        addRow("Saturation",
                () -> signed(s.saturation),
                () -> s.saturation = clamp(s.saturation - 10, -100, 100),
                () -> s.saturation = clamp(s.saturation + 10, -100, 100));
        addRow("Dithering",
                () -> s.dithering ? "On" : "Off",
                () -> s.dithering = !s.dithering,
                () -> s.dithering = !s.dithering);
        addRow("Palette",
                () -> PaletteMode.parse(s.palette).label,
                () -> s.palette = cycle(PaletteMode.parse(s.palette), -1).name(),
                () -> s.palette = cycle(PaletteMode.parse(s.palette), 1).name());
    }

    /** Adds a label with "<" and ">" buttons. Each change saves the settings and rebuilds the preview. */
    private void addRow(String label, Supplier<String> value, Runnable dec, Runnable inc) {
        int y = rowY(rows.size());
        int rx = rightX();
        int rw = rightW();
        rows.add(new Row(label, value));
        button(rx + rw - 66, y, 20, 18, "<", b -> {
            dec.run();
            afterChange();
        });
        button(rx + rw - 20, y, 20, 18, ">", b -> {
            inc.run();
            afterChange();
        });
    }

    private void buildMaps() {
        button(wsX1 - 160, wsY0, 160, 20, "Reset All Overrides", b -> {
            MapOverrideManager.Result r = MapOverrideManager.clearAll(client);
            setStatus(r.message(), C_GOOD);
            rebuild();
        });
        int i = 0;
        for (int id : MapOverrideManager.ids()) {
            if (i >= 8) {
                break;
            }
            int y = wsY0 + 56 + i * 26;
            button(wsX1 - 80, y, 80, 20, "Reset", b -> {
                MapOverrideManager.Result r = MapOverrideManager.remove(client, id);
                setStatus(r.message(), r.ok() ? C_GOOD : C_BAD);
                rebuild();
            });
            i++;
        }
    }

    private void buildSettings() {
        Settings s = ConfigManager.get();
        int y = wsY0 + 4;
        button(wsX0, y, 300, 20, "Remember last image: " + onOff(s.rememberImage), b -> {
            s.rememberImage = !s.rememberImage;
            afterChange();
            rebuild();
        });
        button(wsX0, y + 26, 300, 20, "Confirm before replacing an override: " + onOff(s.confirmOverride), b -> {
            s.confirmOverride = !s.confirmOverride;
            afterChange();
            rebuild();
        });
        button(wsX0, y + 60, 180, 20, "Reset All Settings", b -> {
            ConfigManager.resetToDefaults();
            refreshPreview();
            setStatus("All settings were reset to defaults.", C_GOOD);
            rebuild();
        });
    }

    // ---------------------------------------------------------------- actions

    private void pasteFromClipboard() {
        ClipboardManager.Result r = ClipboardManager.readClipboard();
        if (!r.ok()) {
            setStatus(r.error(), C_BAD);
            return;
        }
        setSource(r.image(), "clipboard");
    }

    private void importFile() {
        Path path;
        try {
            path = ClipboardManager.chooseFile();
        } catch (RuntimeException e) {
            setStatus("The file picker is unavailable here. Paste the image instead.", C_BAD);
            return;
        }
        if (path == null) {
            setStatus("Import cancelled.", C_MUTED);
            return;
        }
        ClipboardManager.Result r = ClipboardManager.readFile(path);
        if (!r.ok()) {
            setStatus(r.error(), C_BAD);
            return;
        }
        setSource(r.image(), path.getFileName().toString());
    }

    private void removeImage() {
        if (source != null) {
            source.flush();
        }
        source = null;
        sourceInfo = "";
        thumbnail = null;
        converted = null;
        mapRaster = null;
        deleteRememberedImage();
        setStatus("Image removed.", C_MUTED);
    }

    private void setSource(BufferedImage image, String origin) {
        if (source != null && source != image) {
            source.flush();
        }
        source = image;
        sourceInfo = "Source " + image.getWidth() + "x" + image.getHeight() + " from " + origin;

        BufferedImage thumb = ImageProcessor.thumbnail(image, 96);
        int tw = thumb.getWidth();
        int th = thumb.getHeight();
        thumbnail = new PixelRaster(tw, th, thumb.getRGB(0, 0, tw, th, null, 0, tw));
        thumb.flush();

        if (ConfigManager.get().rememberImage) {
            rememberImage(image);
        }
        refreshPreview();
        setStatus("Image loaded from " + origin + ".", C_GOOD);
    }

    private void refreshPreview() {
        if (source == null) {
            converted = null;
            mapRaster = null;
            return;
        }
        ConversionSettings cs = ConversionSettings.from(ConfigManager.get());
        int[] argb = ImageProcessor.render(source, cs);
        converted = MapColorConverter.convert(argb, cs.dithering(), cs.palette());
        mapRaster = new PixelRaster(MAP_SIZE, MAP_SIZE, converted.argb());
    }

    private void afterChange() {
        ConfigManager.save();
        refreshPreview();
    }

    private void nudge(int dx, int dy) {
        Settings s = ConfigManager.get();
        s.offsetX = clamp(s.offsetX + dx, -100, 100);
        s.offsetY = clamp(s.offsetY + dy, -100, 100);
        afterChange();
    }

    private void resetConversion() {
        Settings s = ConfigManager.get();
        s.scaleMode = "FIT";
        s.target = 128;
        s.pixelation = 1;
        s.imageScale = 100;
        s.offsetX = 0;
        s.offsetY = 0;
        s.brightness = 0;
        s.contrast = 0;
        s.saturation = 0;
        s.dithering = true;
        s.palette = "ALL";
        afterChange();
        setStatus("Conversion settings reset.", C_GOOD);
    }

    private void applyToHeld() {
        if (converted == null) {
            setStatus("Load an image before applying it.", C_BAD);
            return;
        }
        Optional<Integer> id = selectedId();
        if (id.isEmpty()) {
            setStatus("Enter a valid map ID first.", C_BAD);
            return;
        }
        int mapId = id.get();
        if (MapOverrideManager.has(mapId) && ConfigManager.get().confirmOverride && !pendingReplace) {
            pendingReplace = true;
            setStatus("Map #" + mapId + " already has a local override. Press Apply again to replace it.", C_MUTED);
            return;
        }
        pendingReplace = false;
        MapOverrideManager.Result r = MapOverrideManager.applyToHeldMap(client, mapId, converted.colors());
        setStatus(r.message(), r.ok() ? C_GOOD : C_BAD);
        if (r.ok()) {
            rememberId(mapId);
        }
    }

    private void useHeldId() {
        Optional<Integer> held = MapOverrideManager.heldMapId(client);
        if (held.isEmpty()) {
            setStatus("No filled map is in your hand.", C_BAD);
            return;
        }
        String text = String.valueOf(held.get());
        ConfigManager.get().lastMapId = text;
        if (mapIdField != null) {
            mapIdField.setText(text);
        }
        setStatus("Using the held map's ID #" + text + ".", C_GOOD);
    }

    private void exportMap() {
        if (converted == null) {
            setStatus("Load an image before exporting.", C_BAD);
            return;
        }
        Optional<Integer> id = selectedId();
        BufferedImage out = new BufferedImage(MAP_SIZE, MAP_SIZE, BufferedImage.TYPE_INT_ARGB);
        try {
            out.setRGB(0, 0, MAP_SIZE, MAP_SIZE, converted.argb(), 0, MAP_SIZE);
            Path dir = FabricLoader.getInstance().getGameDir().resolve("image2map-exports");
            String name = "map-" + id.map(String::valueOf).orElse("unassigned")
                    + "-" + System.currentTimeMillis() + ".png";
            Path file = dir.resolve(name);
            Files.createDirectories(dir);
            ImageIO.write(out, "png", file.toFile());
            setStatus("Exported " + name + " to image2map-exports.", C_GOOD);
        } catch (IOException e) {
            setStatus("Export failed: " + e.getMessage(), C_BAD);
        } finally {
            out.flush();
        }
    }

    private Optional<Integer> selectedId() {
        return parseMapId(ConfigManager.get().lastMapId.trim());
    }

    private static Optional<Integer> parseMapId(String text) {
        if (text.isEmpty()) {
            return Optional.empty();
        }
        try {
            int value = Integer.parseInt(text);
            return value >= 0 ? Optional.of(value) : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private void rememberId(int id) {
        Settings s = ConfigManager.get();
        String text = String.valueOf(id);
        s.recentMapIds.remove(text);
        s.recentMapIds.add(0, text);
        while (s.recentMapIds.size() > MAX_RECENT) {
            s.recentMapIds.remove(s.recentMapIds.size() - 1);
        }
        ConfigManager.save();
    }

    private void setStatus(String message, int colour) {
        status = message;
        statusColor = colour;
    }

    // ---------------------------------------------------------------- image memory

    private static Path rememberedPath() {
        return ConfigManager.configDir().resolve("last-image.png");
    }

    private void rememberImage(BufferedImage image) {
        try {
            Files.createDirectories(ConfigManager.configDir());
            ImageIO.write(image, "png", rememberedPath().toFile());
        } catch (IOException e) {
            LOGGER.warn("Could not remember the last image", e);
        }
    }

    private void loadRememberedImage() {
        Path path = rememberedPath();
        if (!Files.exists(path)) {
            return;
        }
        ClipboardManager.Result r = ClipboardManager.readFile(path);
        if (r.ok()) {
            setSource(r.image(), "your last session");
        }
    }

    private void deleteRememberedImage() {
        try {
            Files.deleteIfExists(rememberedPath());
        } catch (IOException e) {
            LOGGER.warn("Could not delete the remembered image", e);
        }
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean keyPressed(KeyInput input) {
        boolean ctrl = (input.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0;
        boolean typing = getFocused() instanceof TextFieldWidget;
        if (ctrl && input.key() == GLFW.GLFW_KEY_V && !typing && page == Page.EDITOR) {
            pasteFromClipboard();
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    protected void removed() {
        ConfigManager.save();
        super.removed();
    }

    // ---------------------------------------------------------------- drawing

    /** Draws the background panels. Called by Screen.render before the widgets. */
    @Override
    protected void renderBackground(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        context.fill(0, 0, width, height, C_BG);
        roundRect(context, 8, 8, SIDEBAR_W - 8, height - 16, 12, C_SIDEBAR);
        roundRect(context, SIDEBAR_W + 6, TOP_H, width - SIDEBAR_W - RIGHT_W - 14, height - TOP_H - BOTTOM_H + 4, 12, C_PANEL);
        if (page == Page.EDITOR) {
            roundRect(context, width - RIGHT_W + 4, TOP_H, RIGHT_W - 12, height - TOP_H - BOTTOM_H + 4, 12, C_PANEL);
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        super.render(context, mouseX, mouseY, deltaTicks);

        text(context, "IMAGE2MAP", 20, 18, C_ACCENT);
        text(context, "Premium map editor", 20, 30, C_MUTED);
        int active = page.ordinal();
        context.fill(6, NAV_Y + active * 28 + 4, 9, NAV_Y + active * 28 + 18, C_ACCENT);
        text(context, "Local view only", 20, height - 28, C_MUTED);

        text(context, page.label, wsX0, 14, C_TEXT);
        String shown = textRenderer.trimToWidth(status, Math.max(80, wsX1 - wsX0 - 130));
        text(context, shown, wsX1 - textRenderer.getWidth(shown), 14, statusColor);

        switch (page) {
            case DASHBOARD -> drawDashboard(context);
            case EDITOR -> drawEditor(context);
            case MAPS -> drawMaps(context);
            case SETTINGS -> drawSettings(context);
            case ABOUT -> drawAbout(context);
        }
    }

    private void drawEditor(DrawContext c) {
        int cx0 = wsX0;
        int cx1 = wsX1;
        int cy0 = wsY0 + 28;
        int cy1 = wsY1 - 48;
        double zoom = mapZoom / 100.0;

        switch (viewMode) {
            case SPLIT -> {
                int half = (cx1 - cx0 - 10) / 2;
                drawPanel(c, cx0, cy0, half, cy1 - cy0, thumbnail, "Original", 1.0);
                drawPanel(c, cx0 + half + 10, cy0, cx1 - cx0 - half - 10, cy1 - cy0, mapRaster, "Map preview", zoom);
            }
            case MAP -> drawPanel(c, cx0, cy0, cx1 - cx0, cy1 - cy0, mapRaster, "Map preview", zoom);
            case ORIGINAL -> drawPanel(c, cx0, cy0, cx1 - cx0, cy1 - cy0, thumbnail, "Original", 1.0);
        }

        String info = converted == null
                ? "No conversion yet"
                : sourceInfo + "  |  Output " + MAP_SIZE + "x" + MAP_SIZE + "  |  "
                    + converted.distinctColors() + " map colours  |  Zoom " + mapZoom + "%";
        text(c, textRenderer.trimToWidth(info, wsX1 - wsX0), wsX0, wsY1 - 40, C_MUTED);

        int rx = rightX();
        text(c, "MAP ID", rx, wsY0, C_MUTED);
        String idText = ConfigManager.get().lastMapId.trim();
        if (idText.isEmpty()) {
            text(c, "Enter a map ID, for example 1234.", rx, wsY0 + 36, C_MUTED);
        } else {
            Optional<Integer> id = parseMapId(idText);
            if (id.isEmpty()) {
                text(c, "Invalid: use a whole number from 0 upward.", rx, wsY0 + 36, C_BAD);
            } else {
                String suffix = MapOverrideManager.has(id.get()) ? "  (local override active)" : "";
                text(c, "Valid map ID #" + id.get() + suffix, rx, wsY0 + 36, C_GOOD);
            }
        }
        text(c, "CONVERSION", rx, rowY(0) - 14, C_MUTED);

        int valueRight = rx + rightW() - 72;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int y = rowY(i) + 5;
            text(c, row.label(), rx, y, C_TEXT);
            String value = row.value().get();
            text(c, value, valueRight - textRenderer.getWidth(value), y, C_ACCENT);
        }
    }

    private void drawDashboard(DrawContext c) {
        int y = wsY0 + 6;
        text(c, "Welcome to Image2Map", wsX0, y, C_TEXT);
        text(c, "Image: " + (source == null ? "none loaded" : sourceInfo), wsX0, y + 26, C_MUTED);
        text(c, "Output: " + (converted == null ? "not converted" : MAP_SIZE + "x" + MAP_SIZE + " map image"), wsX0, y + 40, C_MUTED);
        String held = MapOverrideManager.heldMapId(client).map(id -> "#" + id).orElse("none");
        text(c, "Held filled map: " + held, wsX0, y + 54, C_MUTED);
        text(c, "Local overrides: " + MapOverrideManager.ids().size(), wsX0, y + 68, C_MUTED);
        text(c, "Press I anywhere in the game to open this editor (change it under Controls).", wsX0, y + 100, C_MUTED);
    }

    private void drawMaps(DrawContext c) {
        int y = wsY0 + 4;
        String held = MapOverrideManager.heldMapId(client).map(id -> "#" + id).orElse("no filled map");
        text(c, "Held map: " + held, wsX0, y, C_TEXT);
        text(c, "Overrides change only your client's view. The server's map data is never modified.", wsX0, y + 16, C_MUTED);
        if (MapOverrideManager.ids().isEmpty()) {
            text(c, "No local overrides yet. Use Apply to Held Map in the Image Editor.", wsX0, wsY0 + 56, C_MUTED);
            return;
        }
        int i = 0;
        for (int id : MapOverrideManager.ids()) {
            if (i >= 8) {
                break;
            }
            text(c, "Map #" + id + "  (local override active)", wsX0, wsY0 + 62 + i * 26, C_TEXT);
            i++;
        }
    }

    private void drawSettings(DrawContext c) {
        int y = wsY0 + 4 + 84;
        text(c, "Conversion settings and the map ID are always remembered between launches.", wsX0, y, C_MUTED);
        text(c, "Open keybind: Options > Controls > Image2Map (default I).", wsX0, y + 14, C_MUTED);
        text(c, "Settings file: config/image2map/settings.json", wsX0, y + 28, C_MUTED);
    }

    private void drawAbout(DrawContext c) {
        int y = wsY0 + 6;
        text(c, "Image2Map", wsX0, y, C_TEXT);
        text(c, "Paste or import an image, convert it to real map colours, preview it, and apply it to a held map.", wsX0, y + 16, C_MUTED);
        text(c, "Limitation: a map's data belongs to the server. Apply to Held Map is a local client override only.", wsX0, y + 30, C_MUTED);
        text(c, "Other players never see it, and the server's next update to that map replaces it.", wsX0, y + 44, C_MUTED);
        text(c, "Drag and drop is not supported. Use Ctrl+V or Import File.", wsX0, y + 58, C_MUTED);
    }

    /** A framed panel with a checkerboard background and the raster centred inside. */
    private void drawPanel(DrawContext c, int x, int y, int w, int h, PixelRaster raster, String label, double zoom) {
        roundRect(c, x, y, w, h, 10, C_EDGE);
        roundRect(c, x + 1, y + 1, w - 2, h - 2, 9, C_PANEL);
        text(c, label, x + 10, y + 8, C_MUTED);

        int ax = x + 8;
        int ay = y + 24;
        int aw = Math.max(1, w - 16);
        int ah = Math.max(1, h - 32);
        drawChecker(c, ax, ay, aw, ah);

        if (raster == null) {
            String empty = "No image loaded";
            text(c, empty, x + w / 2 - textRenderer.getWidth(empty) / 2, y + h / 2, C_MUTED);
            return;
        }
        double base = Math.min((double) aw / raster.width(), (double) ah / raster.height());
        double px = base * zoom;
        double dw = raster.width() * px;
        double dh = raster.height() * px;
        double ox = ax + (aw - dw) / 2.0;
        double oy = ay + (ah - dh) / 2.0;

        c.enableScissor(ax, ay, ax + aw, ay + ah);
        raster.draw(c, ox, oy, px);
        c.disableScissor();
    }

    private static void drawChecker(DrawContext c, int x, int y, int w, int h) {
        int cell = 8;
        for (int cy = 0; cy * cell < h; cy++) {
            for (int cx = 0; cx * cell < w; cx++) {
                int colour = ((cx + cy) & 1) == 0 ? C_CHECK_A : C_CHECK_B;
                int x0 = x + cx * cell;
                int y0 = y + cy * cell;
                c.fill(x0, y0, Math.min(x0 + cell, x + w), Math.min(y0 + cell, y + h), colour);
            }
        }
    }

    private void text(DrawContext c, String s, int x, int y, int colour) {
        c.drawText(textRenderer, Text.literal(s), x, y, colour, false);
    }

    /** Rounded rectangle built from fills, so it needs no textures. */
    private static void roundRect(DrawContext c, int x, int y, int w, int h, int r, int colour) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int rr = Math.min(r, Math.min(w, h) / 2);
        c.fill(x + rr, y, x + w - rr, y + h, colour);
        c.fill(x, y + rr, x + rr, y + h - rr, colour);
        c.fill(x + w - rr, y + rr, x + w, y + h - rr, colour);
        for (int i = 0; i < rr; i++) {
            double dy = rr - i - 0.5;
            int inset = rr - (int) Math.round(Math.sqrt(Math.max(0, rr * rr - dy * dy)));
            c.fill(x + inset, y + i, x + w - inset, y + i + 1, colour);
            c.fill(x + inset, y + h - 1 - i, x + w - inset, y + h - i, colour);
        }
    }

    // ---------------------------------------------------------------- small helpers

    private static String onOff(boolean value) {
        return value ? "On" : "Off";
    }

    private static String signed(int value) {
        return value > 0 ? "+" + value : String.valueOf(value);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int cycleInt(int[] values, int current, int dir) {
        int index = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i] == current) {
                index = i;
            }
        }
        return values[Math.floorMod(index + dir, values.length)];
    }

    private static <E extends Enum<E>> E cycle(E current, int dir) {
        E[] values = current.getDeclaringClass().getEnumConstants();
        return values[Math.floorMod(current.ordinal() + dir, values.length)];
    }
}
