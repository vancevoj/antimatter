package ee.vance.antimatter.mixin.animtex;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import ee.vance.antimatter.modern.AnimatedSprites;
import ee.vance.antimatter.modern.Occlusion;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** render.animTex: see {@link AnimatedSprites}. */
@Mixin(TextureAtlas.class)
abstract class AtlasSheetMixin {
    @Shadow @Final private Identifier location;
    @Shadow private List<TextureAtlasSprite> sprites;
    @Shadow private List<SpriteContents.AnimationState> animatedTexturesStates;
    @Shadow private GpuTextureView[] mipViews;
    @Unique private AnimatedSprites.Sheet antimatter$sheet;

    @WrapMethod(method = "uploadAnimationFrames")
    private void antimatter$together(Operation<Void> game) {
        antimatter$sheet = AnimatedSprites.draw(antimatter$sheet, sprites, animatedTexturesStates, mipViews, game::call);
        if (antimatter$sheet == null || !antimatter$sheet.drew) game.call();
        else if (location.equals(TextureAtlas.LOCATION_BLOCKS)) Occlusion.textures(); // what AtlasFramesMixin does at the head of the game's method
    }

    @Inject(method = "clearTextureData", at = @At("HEAD"))
    private void antimatter$gone(CallbackInfo ci) {
        if (antimatter$sheet != null) antimatter$sheet.close();
        antimatter$sheet = null;
    }
}
