package ee.vance.antimatter.mixin.samemesh;

import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.TranslucencyPointOfView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A section remembers what it looks like. */
@Mixin(CompiledSectionMesh.class)
abstract class MeshSumMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$sum(TranslucencyPointOfView view, SectionCompiler.Results results, long start, CallbackInfo ci) {
        ((CompiledSectionMesh) (Object) this).antimatter$sum = results.antimatter$sum;
    }
}
