package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.util.ResourceLocation;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureManager;
import rip.antimatter.entity.MapAtlas;

@Mixin(targets="net.minecraft.client.gui.MapItemRenderer$Instance")
abstract class MapCell {
    @Shadow @Final private int[] field_148241_e;
    @Unique private MapAtlas am$tile;

    @Inject(method="func_148236_a",at=@At("RETURN"))
    private void am$changed(CallbackInfo ci) { if (am$tile!=null) am$tile.update(); }

    @Redirect(method="func_148237_a",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/texture/TextureManager;bindTexture(Lnet/minecraft/util/ResourceLocation;)V",ordinal=0))
    private void am$bind(TextureManager manager,ResourceLocation id) {
        if (am$tile==null && !Feature.MAP_ATLAS.on()) { manager.bindTexture(id); return; }
        if (am$tile==null || !am$tile.current()) am$tile=new MapAtlas(manager);
        am$tile.bind(manager,id,field_148241_e);
    }

    @Redirect(method="func_148237_a",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/Tessellator;addVertexWithUV(DDDDD)V"))
    private void am$uv(Tessellator builder,double x,double y,double z,double u,double v) {
        if (am$tile!=null && am$tile.cell()) builder.addVertexWithUV(x,y,z,am$tile.u(u),am$tile.v(v));
        else builder.addVertexWithUV(x,y,z,u,v);
    }
}
