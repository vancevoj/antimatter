package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.modern.SectionDraws;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A section says when it draws something else than before. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class RenderSectionDrawsMixin {
    @Inject(method = "setSectionMesh", at = @At("RETURN"))
    private void antimatter$mesh(SectionMesh mesh, CallbackInfoReturnable<SectionMesh> ci) {
        SectionDraws.touch((SectionRenderDispatcher.RenderSection) (Object) this);
    }

    @Inject(method = "reset", at = @At("RETURN"))
    private void antimatter$reset(CallbackInfo ci) {
        SectionDraws.touch((SectionRenderDispatcher.RenderSection) (Object) this);
    }

    @Inject(method = "indexBufferUploadCallback", at = @At("RETURN"))
    private void antimatter$order(CompiledSectionMesh mesh, ChunkSectionLayer layer, boolean sorted, CallbackInfo ci) {
        if (sorted) SectionDraws.touch((SectionRenderDispatcher.RenderSection) (Object) this);
    }
}
