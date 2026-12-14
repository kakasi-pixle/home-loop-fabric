package com.shawarma.performance.mixin;

import com.shawarma.performance.PerformanceClient;
import net.minecraft.client.render.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldRenderer.class)
public abstract class WorldRendererMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void elEswad$skipWorldRendering(CallbackInfo ci) {
        if (PerformanceClient.isAlwaysOn()) {
            ci.cancel();
        }
    }
}
