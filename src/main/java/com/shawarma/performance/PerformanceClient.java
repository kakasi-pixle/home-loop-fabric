package com.shawarma.performance;

import com.shawarma.performance.mixin.GameOptionsAccessor;
import com.shawarma.performance.mixin.SimpleOptionAccessor;
import com.shawarma.performance.mixin.WorldRendererAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.network.message.ChatVisibility;
import net.minecraft.particle.ParticlesMode;
import net.minecraft.sound.SoundCategory;
import net.minecraft.entity.Entity;

import java.util.Objects;

public final class PerformanceClient implements ClientModInitializer {
    private static final int TARGET_FPS = 30;
    private static final int MIN_DISTANCE = 1;
    private static boolean settingsWritten;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(PerformanceClient::applyPerformanceProfile);
    }

    public static boolean isLocalPlayer(Entity entity) {
        MinecraftClient client = MinecraftClient.getInstance();
        return client.player != null && client.player == entity;
    }

    private static void applyPerformanceProfile(MinecraftClient client) {
        if (client == null || client.options == null) return;

        var options = client.options;
        boolean changed = false;

        // Set values directly so vanilla slider limits do not raise the distances.
        changed |= forceRaw(options.getViewDistance(), MIN_DISTANCE);
        changed |= forceRaw(options.getSimulationDistance(), MIN_DISTANCE);

        // Show the player's own model so flying remains visible.
        if (options.getPerspective() != Perspective.THIRD_PERSON_BACK) {
            options.setPerspective(Perspective.THIRD_PERSON_BACK);
            changed = true;
        }

        changed |= force(options.getMaxFps(), TARGET_FPS);
        changed |= force(options.getEnableVsync(), false);
        changed |= force(options.getChatVisibility(), ChatVisibility.FULL);
        changed |= force(options.getSoundVolumeOption(SoundCategory.MASTER), 0.0D);

        // Minimize optional visual workload.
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

        // Constrain the client's renderer even if the server advertises a larger range.
        if (client.worldRenderer != null) {
            WorldRendererAccessor renderer = (WorldRendererAccessor) client.worldRenderer;
            if (renderer.elEswad$getViewDistance() != MIN_DISTANCE) {
                renderer.elEswad$setViewDistance(MIN_DISTANCE);
                changed = true;
            }
        }
        GameOptionsAccessor gameOptions = (GameOptionsAccessor) options;
        if (gameOptions.elEswad$getServerViewDistance() != MIN_DISTANCE) {
            gameOptions.elEswad$setServerViewDistance(MIN_DISTANCE);
            changed = true;
        }

        if (changed || !settingsWritten) {
            options.write();
            options.sendClientSettings();
            settingsWritten = true;
        }
    }

    private static <T> boolean force(SimpleOption<T> option, T value) {
        if (Objects.equals(option.getValue(), value)) return false;
        T before = option.getValue();
        option.setValue(value);
        return !Objects.equals(before, option.getValue());
    }

    private static boolean forceRaw(SimpleOption<Integer> option, int value) {
        if (Objects.equals(option.getValue(), value)) return false;
        ((SimpleOptionAccessor) (Object) option).elEswad$setRawValue(value);
        return true;
    }
}
