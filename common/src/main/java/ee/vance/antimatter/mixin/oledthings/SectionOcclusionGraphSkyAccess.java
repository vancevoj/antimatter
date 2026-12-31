package ee.vance.antimatter.mixin.oledthings;

import net.minecraft.client.renderer.SectionOcclusionGraph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** The graph state vanilla draws from, and whether a new one is being built or waits to be applied. */
@Mixin(SectionOcclusionGraph.class)
public interface SectionOcclusionGraphSkyAccess {
    @Accessor("currentGraph")
    AtomicReference<?> antimatter$oledCurrent();

    @Accessor("needsFullUpdate")
    boolean antimatter$oledNeedsFull();

    @Accessor("fullUpdateTask")
    Future<?> antimatter$oledFullTask();

    @Accessor("needsFrustumUpdate")
    AtomicBoolean antimatter$oledNeedsFrustum();
}
