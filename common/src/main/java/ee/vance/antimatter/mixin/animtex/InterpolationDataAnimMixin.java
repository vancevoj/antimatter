package ee.vance.antimatter.mixin.animtex;

import ee.vance.antimatter.animtex.AnimTex;
import ee.vance.antimatter.animtex.SpriteSlot;
import ee.vance.antimatter.animtex.SpriteState;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An interpolated animation (lava, magma and the like) blends its frames on the CPU every tick and then uploads the
 * blend. When that upload would be held (nobody drew the sprite lately), the blend is skipped too; the replay before
 * the sprite is next drawn blends for the ticker's state then, which is the state of the last tick: the same pixels.
 */
@Mixin(targets = "net.minecraft.client.renderer.texture.SpriteContents$InterpolationData")
abstract class InterpolationDataAnimMixin {
    @Shadow
    @Final
    SpriteContents this$0;

    // Equal adjacent frame indices skip the entire loop. They must leave a previous real upload owed.
    @Inject(method = "uploadInterpolatedFrame", at = @At(value = "FIELD", ordinal = 0,
            target = "Lnet/minecraft/client/renderer/texture/SpriteContents$InterpolationData;activeFrame:[Lcom/mojang/blaze3d/platform/NativeImage;"),
            cancellable = true)
    private void antimatter$skipBlend(int x, int y, @Coerce Object ticker, CallbackInfo ci) {
        SpriteState s = ((SpriteSlot) (Object) this$0).antimatter$anim();
        if (s != null && AnimTex.holdBlend(s, x, y, this, ticker)) {
            ci.cancel();
        }
    }
}
