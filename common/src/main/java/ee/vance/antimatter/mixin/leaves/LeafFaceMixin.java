package ee.vance.antimatter.mixin.leaves;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.terrain.LeafCulling;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keep every existing veto. Only section builds can opt into the extra test. */
@Mixin(Block.class)
abstract class LeafFaceMixin {
    @ModifyReturnValue(method = "shouldRenderFace", at = @At("RETURN"))
    private static boolean antimatter$leafFace(boolean visible, BlockState state, BlockGetter level,
                                               BlockPos pos, Direction face, BlockPos other) {
        return visible && (!(state.getBlock() instanceof LeavesBlock)
                || !LeafCulling.hidden(level, state, pos, face));
    }
}
