package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.entity.RenderItem;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.IIcon;
import rip.antimatter.gl.GL;
import net.minecraft.item.ItemStack;
import rip.antimatter.entity.IconAtlas;

@Mixin(RenderItem.class)
abstract class IconCells {
    @Shadow public float zLevel;
    @Inject(method="renderItemIntoGUI",at=@At("HEAD"),cancellable=true)
    private void am$icon(FontRenderer font,TextureManager textures,ItemStack item,int x,int y,CallbackInfo ci) {
        if (!rip.antimatter.core.Feature.GUI_ATLAS.on() || item == null) return;
        if (IconAtlas.draw(item,x,y,zLevel)) ci.cancel();
    }
    @Inject(method="renderItemIntoGUI",at=@At("RETURN"))
    private void am$verify(CallbackInfo ci) { IconAtlas.after(); }

    @Inject(method="renderIcon",at=@At("HEAD"),cancellable=true)
    private void am$quad(int x,int y,IIcon tile,int w,int h,CallbackInfo ci) {
        if (Feature.QUAD_FAST.on() && GL.sprite(x,y,w,h,zLevel,tile.getMinU(),tile.getMinV(),
                tile.getMaxU(),tile.getMaxV())) ci.cancel();
    }
}
