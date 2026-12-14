package com.shawarma.performance.mixin;

import com.shawarma.performance.PerformanceClient;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerEntityRenderer.class)
public abstract class PlayerEntityRendererMixin {
    @Inject(method = "shouldRenderFeatures", at = @At("HEAD"), cancellable = true)
    private void elEswad$hidePlayerEquipment(
            PlayerEntityRenderState state,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (PerformanceClient.isEnabled()) {
            cir.setReturnValue(false);
        }
    }
}
