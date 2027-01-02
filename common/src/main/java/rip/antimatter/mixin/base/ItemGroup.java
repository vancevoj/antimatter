package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.ItemRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.renderer.Tessellator;

/** The six faces of a flat item share texture and transform. The normal lives on each vertex. */
@Mixin(ItemRenderer.class)
abstract class ItemGroup {
    @Unique private static int am$face;
    @Unique private static boolean am$combine;

    @Inject(method="renderItemIn2D",at=@At("HEAD"))
    private static void am$begin(Tessellator target,float u,float v,float u2,float v2,int w,int h,float z,CallbackInfo ci) {
        am$face=0;
        am$combine=Feature.ITEM_LISTS.on() && target==Tessellator.instance && w>0 && h>0 && w<=256 && h<=256;
    }

    @Redirect(method="renderItemIn2D",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/Tessellator;startDrawingQuads()V"))
    private static void am$start(Tessellator target) {
        if (!am$combine || am$face==0) target.startDrawingQuads();
    }

    @Redirect(method="renderItemIn2D",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/Tessellator;draw()I"))
    private static int am$finish(Tessellator target) {
        return !am$combine || ++am$face==6 ? target.draw() : 0;
    }
}
