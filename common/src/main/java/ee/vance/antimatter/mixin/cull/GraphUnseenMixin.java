package ee.vance.antimatter.mixin.cull;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.modern.Unseen;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Which walk through the sections the list of land in view comes from. */
@Mixin(SectionOcclusionGraph.class)
abstract class GraphUnseenMixin {
    @ModifyExpressionValue(method = "addSectionsInFrustum", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/atomic/AtomicReference;get()Ljava/lang/Object;"))
    private Object antimatter$walk(Object state) {
        Unseen.filled((SectionOcclusionGraph.GraphState) state);
        return state;
    }
}
