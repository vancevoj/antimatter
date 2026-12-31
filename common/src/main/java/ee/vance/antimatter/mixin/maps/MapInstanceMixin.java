package ee.vance.antimatter.mixin.maps;

import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.maps.MapAtlas;
import ee.vance.antimatter.maps.MapTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Maps draw from a shared atlas page (see {@link MapAtlas}). Only the map quad changes: its buffer (the page's render
 * type instead of the map's own) and its vertex color bytes, which carry the layer (vanilla's color there is always
 * white, and the atlas shader uses constant white). Positions, UVs, light and the decorations stay vanilla's.
 */
@Mixin(targets = "net.minecraft.client.gui.MapRenderer$MapInstance")
public abstract class MapInstanceMixin {
    @Shadow @Final private DynamicTexture texture;

    @Unique private MapAtlas.Slot antimatter$slot;
    @Unique private boolean antimatter$cellStale = true;
    @Unique private boolean antimatter$inAtlas;

    @Redirect(method = "<init>", at = @At(value = "NEW", target = "(IIZ)Lnet/minecraft/client/renderer/texture/DynamicTexture;"))
    private DynamicTexture antimatter$ownTexture(int width, int height, boolean calloc) {
        return MapTexture.create(width, height, calloc);
    }

    /** New pixels: the cell and the map's own texture are both refreshed on their next use, not now. */
    @Redirect(method = "updateTexture", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/DynamicTexture;upload()V"))
    private void antimatter$deferUpload(DynamicTexture tex) {
        if (tex instanceof MapTexture own) {
            own.markStale();
            this.antimatter$cellStale = true;
        } else {
            tex.upload();
        }
    }

    @Redirect(method = "draw", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/renderer/MultiBufferSource;getBuffer(Lnet/minecraft/client/renderer/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private VertexConsumer antimatter$mapBuffer(MultiBufferSource source, RenderType own) {
        this.antimatter$inAtlas = false;
        if (Feature.MAP_ATLAS.on() && this.texture instanceof MapTexture) {
            try {
                if (this.antimatter$slot == null) {
                    this.antimatter$slot = MapAtlas.allocate();
                    this.antimatter$cellStale = true;
                }
                MapAtlas.Slot s = this.antimatter$slot;
                if (s != null && (!this.antimatter$cellStale || MapAtlas.upload(s, this.texture.getPixels()))) {
                    this.antimatter$cellStale = false;
                    VertexConsumer vc = source.getBuffer(s.type());
                    this.antimatter$inAtlas = true;
                    MapAtlas.atlasQuads++;
                    return vc;
                }
            } catch (Throwable t) {
                this.antimatter$inAtlas = false;
                Guard.fail(Feature.MAP_ATLAS, t);
            }
        }
        MapAtlas.ownQuads++;
        return source.getBuffer(own);
    }

    @Redirect(method = "draw",
            slice = @Slice(
                    from = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/client/renderer/MultiBufferSource;getBuffer(Lnet/minecraft/client/renderer/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"),
                    to = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/saveddata/maps/MapItemSavedData;getDecorations()Ljava/lang/Iterable;")),
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;color(IIII)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private VertexConsumer antimatter$layerColor(VertexConsumer vc, int r, int g, int b, int a) {
        int color = a << 24 | r << 16 | g << 8 | b;
        if (this.antimatter$inAtlas) {
            if (color != -1) {
                // another mod tinted the map quad: the atlas cannot carry a tint, later maps go vanilla's way
                Guard.disable(Feature.MAP_ATLAS, "the map quad's color was changed by another mod");
            }
            return vc.setColor(this.antimatter$slot.color());
        }
        return vc.setColor(color);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void antimatter$freeCell(CallbackInfo ci) {
        MapAtlas.free(this.antimatter$slot);
        this.antimatter$slot = null;
        this.antimatter$cellStale = true;
    }
}
