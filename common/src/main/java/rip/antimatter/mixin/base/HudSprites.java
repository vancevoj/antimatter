package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.gl.GL;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

@Mixin(Gui.class)
abstract class HudSprites {
    @Shadow protected float zLevel;
    @Inject(method="drawTexturedModalRect(IIIIII)V",at=@At("HEAD"),cancellable=true)
    private void am$rect(int x,int y,int u,int v,int w,int h,CallbackInfo ci) {
        if (GL.sprite(x,y,w,h,zLevel,u/256f,v/256f,(u+w)/256f,(v+h)/256f)) ci.cancel();
    }
    @Inject(method="drawTexturedModalRect(IILnet/minecraft/client/renderer/texture/TextureAtlasSprite;II)V",at=@At("HEAD"),cancellable=true)
    private void am$sprite(int x,int y,TextureAtlasSprite sprite,int w,int h,CallbackInfo ci) {
        if (GL.sprite(x,y,w,h,zLevel,sprite.getMinU(),sprite.getMinV(),sprite.getMaxU(),sprite.getMaxV())) ci.cancel();
    }
}
