package com.shawarma.performance.mixin;

import net.minecraft.client.render.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(WorldRenderer.class)
public interface WorldRendererAccessor {
    @Accessor("viewDistance")
    int elEswad$getViewDistance();

    @Accessor("viewDistance")
    void elEswad$setViewDistance(int value);
}
