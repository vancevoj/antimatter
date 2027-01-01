package rip.antimatter.mixin.wgregion;

import rip.antimatter.core.Feature;
import rip.antimatter.worldgen.region.Faces;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** worldgen.region: the faces of a finished tree or building (see {@link Faces}). */
@Mixin(DiscreteVoxelShape.class)
abstract class VoxelFacesMixin {
    @Inject(method = "forAllFaces", at = @At("HEAD"), cancellable = true)
    private void antimatter$faces(DiscreteVoxelShape.IntFaceConsumer consumer, CallbackInfo ci) {
        if (!((Object) this instanceof BitSetDiscreteVoxelShape shape) || !Feature.WORLDGEN_REGION.on()) return;
        Faces.each(shape, shape.storage, consumer);
        ci.cancel();
    }
}
