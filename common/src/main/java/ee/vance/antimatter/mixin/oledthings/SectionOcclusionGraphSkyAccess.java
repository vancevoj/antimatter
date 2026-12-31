package ee.vance.antimatter.mixin.oledthings;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** The graph state the game draws from, and whether a new one is being built or waits to be applied. */
@Mixin(LevelRenderer.class)
public interface SectionOcclusionGraphSkyAccess {
    @Accessor("renderChunkStorage")
    AtomicReference<?> antimatter$oledCurrent();

    @Accessor("needsFullRenderChunkUpdate")
    boolean antimatter$oledNeedsFull();

    @Accessor("lastFullRenderChunkUpdate")
    Future<?> antimatter$oledFullTask();

    @Accessor("needsFrustumUpdate")
    AtomicBoolean antimatter$oledNeedsFrustum();
}
