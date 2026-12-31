package ee.vance.antimatter.mixin.stitch;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.boot.AtlasPaint;
import ee.vance.antimatter.boot.MovingFrames;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureResources;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** An atlas that is painted already goes to the card in one piece (see {@link AtlasPaint}); moving sprites are drawn by the game. */
@Mixin(TextureAtlas.class)
abstract class TextureAtlasPaintMixin {
    @Shadow private @Nullable TextureResources texture;
    @Shadow private List<SpriteContents.AnimationState> animatedTexturesStates;

    @Shadow
    private void uploadAnimationFrames() {
        throw new AssertionError();
    }

    /** The game draws the moving sprites itself: the pictures it needs now are made first. */
    @Inject(method = "uploadAnimationFrames", at = @At("HEAD"))
    private void antimatter$frames(CallbackInfo ci) {
        for (SpriteContents.AnimationState s : animatedTexturesStates) MovingFrames.ready(s);
    }

    @WrapOperation(method = "upload", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/TextureAtlas;uploadInitialContents()V"))
    private void antimatter$whole(TextureAtlas self, Operation<Void> own, @Local(argsOnly = true) SpriteLoader.Preparations preparations) {
        if (!(preparations.readyForUpload() instanceof AtlasPaint p) || texture == null || !p.upload(texture.texture())) {
            own.call(self);
            return;
        }
        uploadAnimationFrames();
    }
}
