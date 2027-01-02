package rip.antimatter.mixin.distantland;

import com.mojang.blaze3d.textures.GpuSampler;
import rip.antimatter.core.Feature;
import rip.antimatter.land.LandHooks;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Distant land is made ready before the solid blocks and drawn after them. */
@Mixin(ChunkSectionsToRender.class)
abstract class LandGroupMixin {
    @Inject(method = "renderGroup", at = @At("HEAD"))
    private void antimatter$prepareLand(ChunkSectionLayerGroup group, GpuSampler sampler, CallbackInfo ci) {
        if (group == ChunkSectionLayerGroup.OPAQUE && Feature.DISTANT_LAND.on()) LandHooks.prepare();
    }

    @Inject(method = "renderGroup", at = @At("RETURN"))
    private void antimatter$land(ChunkSectionLayerGroup group, GpuSampler sampler, CallbackInfo ci) {
        if (group == ChunkSectionLayerGroup.OPAQUE && Feature.DISTANT_LAND.on()) LandHooks.draw();
    }
}
