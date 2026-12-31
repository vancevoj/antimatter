package ee.vance.antimatter.mixin.joinmesh;

import ee.vance.antimatter.join.JoinFirstView;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * First view: vanilla sends a section's first mesh to the high priority (distance-sorted) queue once it was cancelled
 * three times ({@code initialCompilationCancelCount > 2}); near the camera during the first view it goes there at once.
 */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class RenderSectionFirstViewMixin {
    // Forge asks whether the section was built before instead of counting.
    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "createCompileTask", index = 4, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection$RebuildTask;<init>(Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;Lnet/minecraft/world/level/ChunkPos;DLnet/minecraft/client/renderer/chunk/RenderChunkRegion;Z)V"))
    private boolean antimatter$nearFirst(boolean soon) {
        return soon || JoinFirstView.nearFirst(((SectionRenderDispatcher.RenderSection) (Object) this).getOrigin());
    }
}
