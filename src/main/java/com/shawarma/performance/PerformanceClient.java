package com.shawarma.performance;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.InactivityFpsLimit;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.network.message.ChatVisibility;
import net.minecraft.particle.ParticlesMode;
import net.minecraft.sound.SoundCategory;

import java.util.Objects;

public final class PerformanceClient implements ClientModInitializer {
    private static final int TARGET_FPS = 10;
    private static boolean settingsWritten;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(PerformanceClient::applyIdleProfile);
    }

    /**
     * Always on. No keybind, toggle, activation screen, or user-facing controls.
     * The profile is re-applied if another screen changes the options.
     */
    public static boolean isAlwaysOn() {
        return true;
    }

    private static void applyIdleProfile(MinecraftClient client) {
        if (client == null || client.options == null) return;

        var options = client.options;
        boolean changed = false;

        // Distance and frame-rate limits.
        changed |= force(options.getViewDistance(), 1);
        changed |= force(options.getSimulationDistance(), 1);
        changed |= force(options.getMaxFps(), TARGET_FPS);
        changed |= force(options.getInactivityFpsLimit(), InactivityFpsLimit.AFK);
        changed |= force(options.getEnableVsync(), false);

        // Mute all game audio and hide incoming chat on this client.
        changed |= force(options.getSoundVolumeOption(SoundCategory.MASTER), 0.0D);
        changed |= force(options.getChatVisibility(), ChatVisibility.HIDDEN);

        // Reduce chunk, entity, weather, and particle work.
        changed |= force(options.getEntityDistanceScaling(), 0.5D);
        changed |= force(options.getBiomeBlendRadius(), 0);
        changed |= force(options.getChunkFade(), 0.0D);
        changed |= force(options.getCloudRenderMode(), CloudRenderMode.OFF);
        changed |= force(options.getCloudRenderDistance(), 0);
        changed |= force(options.getWeatherRadius(), 0);
        changed |= force(options.getParticles(), ParticlesMode.MINIMAL);
        changed |= force(options.getMipmapLevels(), 0);
        changed |= force(options.getMaxAnisotropy(), 1);

        // Turn off optional visual effects.
        changed |= force(options.getEntityShadows(), false);
        changed |= force(options.getAo(), false);
        changed |= force(options.getVignette(), false);
        changed |= force(options.getHideLightningFlashes(), true);
        changed |= force(options.getFovEffectScale(), 0.0D);
        changed |= force(options.getDistortionEffectScale(), 0.0D);
        changed |= force(options.getDarknessEffectScale(), 0.0D);
        changed |= force(options.getDamageTiltStrength(), 0.0D);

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
