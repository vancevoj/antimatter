package ee.vance.antimatter.mixin.animtex;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.animtex.AnimTex;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

/** Which block atlas sprites animate (their tickers are created at upload), and the atlas tick boundaries. */
@Mixin(TextureAtlas.class)
public abstract class TextureAtlasAnimMixin {
    @Unique
    private List<TextureAtlasSprite> antimatter$animated;

    @WrapOperation(method = "upload", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;createTicker()Lnet/minecraft/client/renderer/texture/TextureAtlasSprite$Ticker;"))
    private TextureAtlasSprite.Ticker antimatter$animatedSprite(TextureAtlasSprite sprite, Operation<TextureAtlasSprite.Ticker> original) {
        TextureAtlasSprite.Ticker t = original.call(sprite);
        if (t != null) {
            if (antimatter$animated == null) {
                antimatter$animated = new ArrayList<>();
            }
            antimatter$animated.add(sprite);
        }
        return t;
    }

    @Inject(method = "clearTextureData", at = @At("HEAD"))
    private void antimatter$clearing(CallbackInfo ci) {
        AnimTex.atlasCleared((TextureAtlas) (Object) this);
    }

    @Inject(method = "upload", at = @At("RETURN"))
    private void antimatter$uploaded(SpriteLoader.Preparations preparations, CallbackInfo ci) {
        List<TextureAtlasSprite> list = antimatter$animated;
        antimatter$animated = null;
        AnimTex.atlasUploaded((TextureAtlas) (Object) this, list == null ? List.of() : list);
    }

    @Inject(method = "cycleAnimationFrames", at = @At("HEAD"))
    private void antimatter$cycleBegin(CallbackInfo ci) {
        AnimTex.cycle((TextureAtlas) (Object) this, true);
    }

    @Inject(method = "cycleAnimationFrames", at = @At("RETURN"))
    private void antimatter$cycleEnd(CallbackInfo ci) {
        AnimTex.cycle((TextureAtlas) (Object) this, false);
    }
}
