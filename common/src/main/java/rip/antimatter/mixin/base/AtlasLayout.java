package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.texture.Stitcher;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.early.AtlasFiles;
import net.minecraft.client.renderer.texture.*;
import java.util.*;

@Mixin(Stitcher.class)
abstract class AtlasLayout {
    @Shadow @Final private int maxWidth,maxHeight,maxTileDimension,mipmapLevelStitcher;
    @Shadow @Final private Set<Stitcher.Holder> setStitchHolders;
    @Shadow private int currentWidth,currentHeight;
    @Unique private AtlasFiles am$file;
    @Inject(method="doStitch",at=@At("HEAD"),cancellable=true)
    private void am$layout(CallbackInfo ci) {
        am$file=AtlasFiles.open(setStitchHolders,mipmapLevelStitcher,maxWidth,maxHeight,maxTileDimension);
        if (am$file!=null && am$file.matched()) {
            currentWidth=am$file.width;
            currentHeight=am$file.height;
            ci.cancel();
        }
    }
    @Inject(method="getStichSlots",at=@At("HEAD"),cancellable=true)
    private void am$restore(CallbackInfoReturnable<List<TextureAtlasSprite>> ci) {
        if (am$file!=null && am$file.matched()) ci.setReturnValue(am$file.positions(currentWidth,currentHeight,null));
    }
    @Inject(method="getStichSlots",at=@At("RETURN"))
    private void am$positions(CallbackInfoReturnable<List<TextureAtlasSprite>> ci) {
        if (am$file!=null && !am$file.matched()) am$file.positions(currentWidth,currentHeight,ci.getReturnValue());
    }
}
