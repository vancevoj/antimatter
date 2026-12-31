package ee.vance.antimatter.mixin.quad;

import ee.vance.antimatter.modern.ItemSheet;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Items the game thread writes itself (in the hand, in menus, glowing ones): in one piece too. */
@Mixin(ItemFeatureRenderer.class)
abstract class ItemWriteMixin {
    @Inject(method = "prepareMainSubmit", at = @At("HEAD"), cancellable = true)
    private void antimatter$whole(ItemFeatureRenderer.Submit item, CallbackInfo ci) {
        if (ItemSheet.draw(item, (ItemFeatureRenderer) (Object) this)) ci.cancel();
    }
}
