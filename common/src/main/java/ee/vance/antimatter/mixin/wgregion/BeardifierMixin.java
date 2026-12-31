package ee.vance.antimatter.mixin.wgregion;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.worldgen.region.Beards;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** worldgen.region: the ground around buildings, piece by piece (see {@link Beards}). */
@Mixin(Beardifier.class)
abstract class BeardifierMixin {
    @Shadow @Final private List<Beardifier.Rigid> pieces;
    @Shadow @Final private List<JigsawJunction> junctions;
    @Shadow @Final private BoundingBox affectedBox;

    @Inject(method = "sampleVolume", at = @At("HEAD"), cancellable = true)
    private void antimatter$pieces(SamplerContext context, DensityBuffer out, DensityVolume volume, CallbackInfo ci) {
        if (!Feature.WORLDGEN_REGION.on()) return;
        out.fill(0.0F);
        if (this.affectedBox != null && volume.intersects(this.affectedBox)) Beards.add(out.asArrayUnsafe(), volume, this.pieces, this.junctions);
        ci.cancel();
    }
}
