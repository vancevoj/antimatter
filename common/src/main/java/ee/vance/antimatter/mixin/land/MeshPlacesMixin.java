package ee.vance.antimatter.mixin.land;

import ee.vance.antimatter.modern.Uploads;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.TranslucencyPointOfView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The section remembers where its layers lie, instead of six maps that know every section. */
@Mixin(CompiledSectionMesh.class)
public abstract class MeshPlacesMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$places(TranslucencyPointOfView view, SectionCompiler.Results results, long start, CallbackInfo ci) {
        if (Uploads.now == null || results.renderedLayers.isEmpty()) return;
        CompiledSectionMesh m = (CompiledSectionMesh) (Object) this;
        Uploads.Place[] places = new Uploads.Place[4];
        results.renderedLayers.forEach((layer, mesh) -> {
            Uploads.Place p = mesh.antimatter$place;
            if (p == null) return;
            p.taken = true;
            places[layer.ordinal()] = p;
        });
        m.antimatter$left = results.renderedLayers.size();
        m.antimatter$places = places;
    }
}
