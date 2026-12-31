package ee.vance.antimatter.mixin.lightengine;

import ee.vance.antimatter.light.LightRun;
import ee.vance.antimatter.light.RunHolder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import net.minecraft.world.level.lighting.SkyLightEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sky light sources of a newly lit chunk (light.engine.sky): vanilla's column fill with the same writes and queue
 * entries in the same order, minus the per-block rewrites of 15 into a layer that is already all 15 (it is still
 * turned into stored data exactly where vanilla's first write would). Also lets the plugin see which other mods change
 * the sky light engine (light.engine.sky steps aside).
 */
@Mixin(SkyLightEngine.class)
public abstract class SkyEngineCheck {
    @Shadow
    @Final
    private ChunkSkyLightSources emptyChunkSources;

    @Inject(method = "propagateLightSources", at = @At("HEAD"), cancellable = true)
    private void antimatter$sources(ChunkPos chunkPos, CallbackInfo ci) {
        LightRun run = ((RunHolder) this).antimatter$run();
        if (run != null && run.active() && run.propagateSources(chunkPos, this.emptyChunkSources)) {
            ci.cancel();
        }
    }
}
