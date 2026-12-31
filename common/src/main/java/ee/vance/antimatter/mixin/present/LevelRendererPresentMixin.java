package ee.vance.antimatter.mixin.present;

import ee.vance.antimatter.present.DirectPresent;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererPresentMixin {
    /** The level clears the whole main target: from here on nothing of the previous frame can show. */
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;clear(IZ)V", ordinal = 0, shift = At.Shift.AFTER), require = 0)
    private void antimatter$cleared(CallbackInfo ci) {
        DirectPresent.onLevelClear();
    }
}
