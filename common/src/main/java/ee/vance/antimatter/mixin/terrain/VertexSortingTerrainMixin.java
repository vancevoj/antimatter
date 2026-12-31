package ee.vance.antimatter.mixin.terrain;

import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.terrain.Terrain;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Translucent quad order: vanilla's exact permutation from a faster sort (worker threads). */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class VertexSortingTerrainMixin {
    @Inject(method = "createVertexSorting", at = @At("HEAD"), cancellable = true)
    private void antimatter$sorting(CallbackInfoReturnable<VertexSorting> cir) {
        VertexSorting fast = Terrain.exactSorting((SectionRenderDispatcher.RenderSection) (Object) this);
        if (fast != null) {
            cir.setReturnValue(fast);
        }
    }
}
