package com.shawarma.performance;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.network.message.ChatVisibility;
import net.minecraft.particle.ParticlesMode;
import net.minecraft.sound.SoundCategory;

import java.util.Objects;

public final class PerformanceClient implements ClientModInitializer {
    private static final int TARGET_FPS = 30;
    private static boolean settingsWritten;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(PerformanceClient::applyPerformanceProfile);
    }

    /**
     * Always-on lightweight settings. All normal gameplay rendering, HUD,
     * chat, player entities, menus, and input handling remain enabled.
     */
    private static void applyPerformanceProfile(MinecraftClient client) {
        if (client == null || client.options == null) return;

        var options = client.options;
        boolean changed = false;

        // Requested distances and frame cap.
        changed |= force(options.getViewDistance(), 1);
        changed |= force(options.getSimulationDistance(), 1);
        changed |= force(options.getMaxFps(), TARGET_FPS);
        changed |= force(options.getEnableVsync(), false);

        // Restore normal, usable chat and audio.
        changed |= force(options.getChatVisibility(), ChatVisibility.FULL);
        changed |= force(options.getSoundVolumeOption(SoundCategory.MASTER), 1.0D);

        // Keep the world and entities visible, while reducing optional visual cost.
        changed |= force(options.getBiomeBlendRadius(), 0);
        changed |= force(options.getChunkFade(), 0.0D);
        changed |= force(options.getCloudRenderMode(), CloudRenderMode.OFF);
        changed |= force(options.getCloudRenderDistance(), 0);
        changed |= force(options.getWeatherRadius(), 0);
        changed |= force(options.getParticles(), ParticlesMode.MINIMAL);
        changed |= force(options.getMipmapLevels(), 0);
        changed |= force(options.getMaxAnisotropy(), 1);
        changed |= force(options.getEntityShadows(), false);
        changed |= force(options.getAo(), false);

        if (changed || !settingsWritten) {
            options.write();
            options.sendClientSettings();
            settingsWritten = true;
        }
    }

    private static <T> boolean force(SimpleOption<T> option, T value) {
        if (Objects.equals(option.getValue(), value)) return false;
        option.setValue(value);
        return true;
    }
}
