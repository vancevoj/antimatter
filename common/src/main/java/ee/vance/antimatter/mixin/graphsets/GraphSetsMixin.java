package ee.vance.antimatter.mixin.graphsets;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.Mirrored;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * terrain.graphSets, see {@link Mirrored}. The game starts the next walk only when the one before is done, so the set the
 * last one read is free again when the next one is handed over.
 */
@Mixin(SectionOcclusionGraph.class)
abstract class GraphSetsMixin {
    @WrapOperation(method = "<init>", at = @At(value = "NEW", ordinal = 0, target = "()Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;"))
    private LongOpenHashSet antimatter$empty(Operation<LongOpenHashSet> plain) {
        return Feature.GRAPH_SETS.on() ? new Mirrored(Mirrored.around(16)) : plain.call();
    }

    @WrapOperation(method = "<init>", at = @At(value = "NEW", ordinal = 1, target = "()Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;"))
    private LongOpenHashSet antimatter$chunks(Operation<LongOpenHashSet> plain) {
        return Feature.GRAPH_SETS.on() ? new Mirrored(Mirrored.around(1)) : plain.call();
    }

    @WrapOperation(method = "scheduleFullUpdate", at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;clone()Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;"))
    private LongOpenHashSet antimatter$second(LongOpenHashSet set, Operation<LongOpenHashSet> clone) {
        return set instanceof Mirrored m ? m.second() : clone.call(set);
    }
}
