package com.image2map.ui;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

/** Registers the Open Image2Map keybind (default I) and opens or closes the editor. */
public final class KeybindManager {
    private static final KeyBinding.Category CATEGORY =
            KeyBinding.Category.create(Identifier.of("image2map", "main"));

    private static final KeyBinding OPEN_KEY = KeyBindingHelper.registerKeyBinding(
            new KeyBinding("key.image2map.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_I, CATEGORY));

    private KeybindManager() {
    }

    /** Touching this method initialises the keybind. Call once from the client entrypoint. */
    public static void register() {
        // The binding is registered when this class is initialised.
    }

    public static void handleTick(MinecraftClient client) {
        while (OPEN_KEY.wasPressed()) {
            if (client.currentScreen instanceof Image2MapScreen) {
                client.setScreen(null);
            } else if (client.currentScreen == null) {
                client.setScreen(new Image2MapScreen());
            }
        }
    }
}
