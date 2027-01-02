package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.gui.MapItemRenderer.Instance;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.util.ResourceLocation;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.TextureManager;
import rip.antimatter.entity.MapAtlas;

@Mixin(Instance.class)
abstract class MapCell {
    @Shadow @Final private int[] mapTextureData;
    @Unique private MapAtlas am$tile;

    @Inject(method="updateMapTexture",at=@At("RETURN"))
    private void am$changed(CallbackInfo ci) { if (am$tile!=null) am$tile.update(); }

    @Redirect(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/texture/TextureManager;bindTexture(Lnet/minecraft/util/ResourceLocation;)V",ordinal=0))
    private void am$bind(TextureManager manager,ResourceLocation id) {
        if (am$tile==null && !Feature.MAP_ATLAS.on()) { manager.bindTexture(id); return; }
        if (am$tile==null || !am$tile.current()) am$tile=new MapAtlas(manager);
        am$tile.bind(manager,id,mapTextureData);
    }

    @Redirect(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/WorldRenderer;tex(DD)Lnet/minecraft/client/renderer/WorldRenderer;"))
    private WorldRenderer am$uv(WorldRenderer builder,double u,double v) {
        if (am$tile!=null && am$tile.cell()) return builder.tex(am$tile.u(u),am$tile.v(v));
        return builder.tex(u,v);
    }
}
