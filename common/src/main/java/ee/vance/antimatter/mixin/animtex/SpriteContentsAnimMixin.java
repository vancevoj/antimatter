package ee.vance.antimatter.mixin.animtex;

import com.mojang.blaze3d.platform.NativeImage;
import ee.vance.antimatter.animtex.AnimTex;
import ee.vance.antimatter.animtex.SpriteSlot;
import ee.vance.antimatter.animtex.SpriteState;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every animation upload (frame change and interpolation) of a tracked sprite passes here during the atlas tick. */
@Mixin(SpriteContents.class)
public abstract class SpriteContentsAnimMixin implements SpriteSlot {
    @Unique
    private SpriteState antimatter$anim;

    @Override
    public SpriteState antimatter$anim() {
        return antimatter$anim;
    }

    @Override
    public void antimatter$setAnim(SpriteState state) {
        antimatter$anim = state;
    }

    @Inject(method = "upload(IIII[Lcom/mojang/blaze3d/platform/NativeImage;)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$holdUpload(int x, int y, int frameX, int frameY, NativeImage[] atlasData, CallbackInfo ci) {
        if (antimatter$anim != null && AnimTex.hold(antimatter$anim, x, y, frameX, frameY, atlasData)) {
            ci.cancel();
        }
    }
}
