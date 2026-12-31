package ee.vance.antimatter.mixin.leaves;

import ee.vance.antimatter.terrain.LeafCulling;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The one switch behind the layer of leaves in the world, in items and in moving blocks. */
@Mixin(ItemBlockRenderTypes.class)
abstract class LeafLayerMixin {
    @ModifyVariable(method = "setFancy", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static boolean antimatter$seeThrough(boolean fancy) {
        return LeafCulling.seeThrough(fancy);
    }
}
