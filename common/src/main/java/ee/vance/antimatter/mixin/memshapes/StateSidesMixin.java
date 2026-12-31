package ee.vance.antimatter.mixin.memshapes;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.memory.FaceIntern;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The list of its six sides every block state keeps: states with the same sides share it ({@link FaceIntern}). */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class StateSidesMixin {
    @Shadow private VoxelShape[] occlusionShapesByFace;

    @Inject(method = "initCache", at = @At("TAIL"))
    private void antimatter$share(CallbackInfo ci) {
        if (Feature.MEM_SHAPES.on()) occlusionShapesByFace = FaceIntern.six(occlusionShapesByFace);
    }
}
