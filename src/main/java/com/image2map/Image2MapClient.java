package com.image2map;

import com.image2map.config.ConfigManager;
import com.image2map.map.MapOverrideManager;
import com.image2map.ui.KeybindManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;

public final class Image2MapClient implements ClientModInitializer {
    /** How often (in ticks) active map overrides are checked and re-applied. */
    private static final int ENFORCE_INTERVAL_TICKS = 10;

    private int tickCounter;

    @Override
    public void onInitializeClient() {
        ConfigManager.load();
        MapOverrideManager.load();
        KeybindManager.register();
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
    }

    private void onClientTick(MinecraftClient client) {
        KeybindManager.handleTick(client);
        tickCounter++;
        if (tickCounter % ENFORCE_INTERVAL_TICKS == 0) {
            MapOverrideManager.enforce(client);
        }
    }
}
