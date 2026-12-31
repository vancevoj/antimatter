package ee.vance.antimatter.batch;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.renderer.RenderType;

/** Implemented by the main buffer source (batch mixin): the few pieces of its run bookkeeping the batcher drives. */
public interface BatchSource {
    /** Drops a builder from the started map without drawing it. */
    void antimatter$forget(RenderType type);

    /** Registers the open run's builder, so vanilla code that looks it up finds it. */
    void antimatter$put(RenderType type, BufferBuilder builder);

    /** Vanilla's switch for a shared run that is not ours: draws and ends it. */
    void antimatter$endShared();
}
