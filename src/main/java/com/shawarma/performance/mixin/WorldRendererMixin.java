package com.shawarma.performance.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.FrameGraphBuilder;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.render.command.OrderedRenderCommandQueueImpl;
import net.minecraft.client.render.state.WorldRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldRenderer.class)
public abstract class WorldRendererMixin {
    @Inject(method = "renderSky", at = @At("HEAD"), cancellable = true)
    private void elEswad$hideSky(
            FrameGraphBuilder frameGraphBuilder,
            Camera camera,
            GpuBufferSlice fogBuffer,
            CallbackInfo ci
    ) {
        ci.cancel();
    }

    @Inject(method = "renderWeather", at = @At("HEAD"), cancellable = true)
    private void elEswad$hideWeather(
            FrameGraphBuilder frameGraphBuilder,
            GpuBufferSlice fogBuffer,
            CallbackInfo ci
    ) {
        ci.cancel();
    }

    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void elEswad$hideClouds(
            FrameGraphBuilder frameGraphBuilder,
            CloudRenderMode mode,
            Vec3d cameraPos,
            long time,
            float tickDelta,
            int cloudColor,
            float cloudHeight,
            CallbackInfo ci
    ) {
        ci.cancel();
    }

    @Inject(method = "renderParticles", at = @At("HEAD"), cancellable = true)
    private void elEswad$hideParticles(
            FrameGraphBuilder frameGraphBuilder,
            GpuBufferSlice fogBuffer,
            CallbackInfo ci
    ) {
        ci.cancel();
    }

    @Inject(method = "renderBlockEntities", at = @At("HEAD"), cancellable = true)
    private void elEswad$hideBlockEntities(
            MatrixStack matrices,
            WorldRenderState renderState,
            OrderedRenderCommandQueueImpl queue,
            CallbackInfo ci
    ) {
        ci.cancel();
    }
}
