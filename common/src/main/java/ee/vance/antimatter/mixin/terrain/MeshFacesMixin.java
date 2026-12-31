package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.modern.FaceOrder;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.TranslucencyPointOfView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The section keeps where each side's faces begin. */
@Mixin(CompiledSectionMesh.class)
public abstract class MeshFacesMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$sides(TranslucencyPointOfView view, SectionCompiler.Results results, long start, CallbackInfo ci) {
        FaceOrder[] faces = new FaceOrder[3];
        results.renderedLayers.forEach((layer, mesh) -> faces[layer.ordinal()] = mesh.antimatter$faces);
        ((CompiledSectionMesh) (Object) this).antimatter$faces = faces;
    }
}
