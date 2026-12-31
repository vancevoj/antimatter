package ee.vance.antimatter.mixin.leaves;

import ee.vance.antimatter.terrain.LeafCulling;
import net.minecraft.world.level.block.LeavesBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The switch behind which sides of leaves the game itself leaves out. */
@Mixin(LeavesBlock.class)
abstract class LeavesBlockMixin {
    @ModifyVariable(method = "setCutoutLeaves", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static boolean antimatter$seeThrough(boolean game) {
        return LeafCulling.seeThrough(game);
    }
}
