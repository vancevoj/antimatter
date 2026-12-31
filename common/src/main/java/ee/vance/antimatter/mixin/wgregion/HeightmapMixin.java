package ee.vance.antimatter.mixin.wgregion;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.worldgen.region.Heights;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/** worldgen.region: the first height maps of a new chunk (see {@link Heights}). */
@Mixin(Heightmap.class)
abstract class HeightmapMixin {
    @Inject(method = "primeHeightmaps", at = @At("HEAD"), cancellable = true)
    private static void antimatter$prime(ChunkAccess chunk, Set<Heightmap.Types> types, CallbackInfo ci) {
        if (types.isEmpty() || chunk.getClass() != ProtoChunk.class || !Feature.WORLDGEN_REGION.on()) return;
        Heights.prime(chunk, types);
        ci.cancel();
    }
}
