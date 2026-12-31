package ee.vance.antimatter.mixin.leaves;

import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.terrain.LeafCulling;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ModelBlockRenderer.class)
abstract class LeafQuadMixin {
    @ModifyVariable(method = "putQuadData", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private BakedQuad antimatter$canopy(BakedQuad face, @Local(argsOnly = true) BlockAndTintGetter level,
                                       @Local(argsOnly = true) BlockState state, @Local(argsOnly = true) BlockPos pos) {
        return LeafCulling.surface(level, state, pos, face);
    }
}
