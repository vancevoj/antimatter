package ee.vance.antimatter.mixin.memshapes;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.memory.FaceIntern;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Sides of shapes made while loading: one object for equal ones ({@link FaceIntern}). */
@Mixin(VoxelShape.class)
public abstract class SideShapeMixin {
    @ModifyReturnValue(method = "calculateFace", at = @At("RETURN"))
    private VoxelShape antimatter$share(VoxelShape side) {
        return Feature.MEM_SHAPES.on() ? FaceIntern.side(side) : side;
    }
}
