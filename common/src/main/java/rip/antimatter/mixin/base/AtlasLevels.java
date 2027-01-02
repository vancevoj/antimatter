package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.early.AtlasFiles;
import net.minecraft.client.renderer.texture.*;
import java.util.*;

@Mixin(TextureAtlasSprite.class)
abstract class AtlasLevels implements AtlasFiles.Rotation {
    @Shadow protected boolean rotated;
    @Override public boolean am$rotated() { return rotated; }
    @Redirect(method="generateMipmaps",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/texture/TextureUtil;generateMipmapData(II[[I)[[I"))
    private int[][] am$levels(int level,int w,int[][] source) {
        return AtlasFiles.levels((TextureAtlasSprite)(Object)this,level,w,source);
    }
}
