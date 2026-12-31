package ee.vance.antimatter.mixin.mesher;

import ee.vance.antimatter.mesher.StateInfo;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fast/fancy graphics changes the layer of leaves: cached render types per state are stale. */
@Mixin(ItemBlockRenderTypes.class)
abstract class ItemBlockRenderTypesMixin {
    @Inject(method = "setFancy", at = @At("RETURN"))
    private static void antimatter$fancy(boolean fancy, CallbackInfo ci) {
        StateInfo.invalidateAll();
    }
}
