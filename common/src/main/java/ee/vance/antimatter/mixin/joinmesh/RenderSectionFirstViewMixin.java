package ee.vance.antimatter.mixin.joinmesh;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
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
    @ModifyExpressionValue(method = "createCompileTask", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/atomic/AtomicInteger;get()I"))
    private int antimatter$nearFirst(int cancelled) {
        if (cancelled <= 2 && JoinFirstView.nearFirst(((SectionRenderDispatcher.RenderSection) (Object) this).getOrigin())) {
            return 3;
        }
        return cancelled;
    }
}
