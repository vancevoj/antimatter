package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.texture.TextureMap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.early.AtlasFiles;
import net.minecraft.client.renderer.texture.*;
import java.util.*;

@Mixin(TextureMap.class)
abstract class AtlasReady {
    @Inject(method="loadTextureAtlas",at=@At("HEAD"))
    private void am$start(CallbackInfo ci) { AtlasFiles.begin(); }

    // Forge moves both the stitch and upload calls into finishLoading.
    @Unique private rip.antimatter.terrain.LeafTextures am$leaves;

    @Redirect(method = {"loadTextureAtlas", "finishLoading"}, at = @At(value = "INVOKE",
            ordinal = 0, target = "Lnet/minecraft/client/renderer/texture/Stitcher;getStichSlots()Ljava/util/List;"))
    private List<TextureAtlasSprite> am$tiles(Stitcher stitcher) {
        List<TextureAtlasSprite> sprites = stitcher.getStichSlots();
        am$leaves = rip.antimatter.terrain.LeafTextures.prepare(
                stitcher.getCurrentWidth(), stitcher.getCurrentHeight(), sprites);
        return sprites;
    }

    @Redirect(method = {"loadTextureAtlas", "finishLoading"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;getFrameTextureData(I)[[I"))
    private int[][] am$foliage(TextureAtlasSprite sprite, int frame) {
        int[][] pixels = sprite.getFrameTextureData(frame);
        if (am$leaves != null && frame == 0) am$leaves.upload(sprite, pixels);
        return pixels;
    }

    @Inject(method="loadTextureAtlas",at=@At("RETURN"))
    private void am$end(CallbackInfo ci) {
        if (am$leaves != null) am$leaves.publish();
        am$leaves = null;
        AtlasFiles.finish();
    }
}
