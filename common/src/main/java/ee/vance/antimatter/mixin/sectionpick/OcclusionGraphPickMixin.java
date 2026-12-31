package ee.vance.antimatter.mixin.sectionpick;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.frame.SectionPick;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;

/** The walk over every reachable section when the view changes (see {@link SectionPick}). */
@Mixin(SectionOcclusionGraph.class)
abstract class OcclusionGraphPickMixin {
    @WrapOperation(method = "addSectionsInFrustum", at = @At(value = "INVOKE", target = "Ljava/util/LinkedHashSet;iterator()Ljava/util/Iterator;"))
    private Iterator<?> antimatter$pick(LinkedHashSet<?> nodes, Operation<Iterator<?>> original, @Local(argsOnly = true) Frustum frustum,
                                        @Local(argsOnly = true) List<SectionRenderDispatcher.RenderSection> out) {
        return SectionPick.pick(nodes, frustum, out) ? Collections.emptyIterator() : original.call(nodes);
    }
}
