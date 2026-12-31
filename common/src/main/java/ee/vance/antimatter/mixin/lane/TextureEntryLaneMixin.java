package ee.vance.antimatter.mixin.lane;

import ee.vance.antimatter.lane.Lane;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A texture both halves want is loaded once. */
@Mixin(targets = "net.minecraft.client.renderer.texture.TextureManager$Entry")
public abstract class TextureEntryLaneMixin {
    @org.spongepowered.asm.mixin.Shadow private net.minecraft.client.renderer.texture.TextureHandle current;

    @Inject(method = "loadCurrentTexture", at = @At("HEAD"), cancellable = true)
    private void antimatter$once(CallbackInfo ci) {
        Lane.join();
        if (current != null) ci.cancel();
    }
}
