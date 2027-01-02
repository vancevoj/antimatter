package rip.antimatter.mixin.leaves;

import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.world.level.block.LeavesBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import rip.antimatter.terrain.LeafCulling;

/** The switches behind which sides of leaves the game itself leaves out, and whether they have holes. */
@Mixin({LeavesBlock.class, ItemBlockRenderTypes.class})
abstract class LeavesBlockMixin {
    @ModifyVariable(method = "setCutoutLeaves", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static boolean antimatter$seeThrough(boolean game) {
        return LeafCulling.seeThrough(game);
    }
}
