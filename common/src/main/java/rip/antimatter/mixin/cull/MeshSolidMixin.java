package rip.antimatter.mixin.cull;

import rip.antimatter.modern.HiddenLand;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.TranslucencyPointOfView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The walls stay with the mesh that shows them. */
@Mixin(CompiledSectionMesh.class)
abstract class MeshSolidMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$walls(TranslucencyPointOfView view, SectionCompiler.Results results, CallbackInfo ci) {
        ((CompiledSectionMesh) (Object) this).antimatter$solid = results.antimatter$solid;
        if (results.antimatter$bounds != null) ((CompiledSectionMesh) (Object) this).antimatter$place = new HiddenLand.Place(results.antimatter$bounds);
    }
}
