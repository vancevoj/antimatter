package ee.vance.antimatter.mixin.lightengine;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import net.minecraft.world.level.lighting.LightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The parts of vanilla's light engine the new engine works on (its storage, chunk source and queues). */
@Mixin(LightEngine.class)
public interface EngineAccess {
    @Accessor("storage")
    LayerLightSectionStorage<?> antimatter$storage();

    @Accessor("chunkSource")
    LightChunkGetter antimatter$chunkSource();

    @Accessor("blockNodesToCheck")
    LongOpenHashSet antimatter$nodesToCheck();

    @Accessor("decreaseQueue")
    LongArrayFIFOQueue antimatter$decreaseQueue();

    @Accessor("increaseQueue")
    LongArrayFIFOQueue antimatter$increaseQueue();

    @Invoker("clearChunkCache")
    void antimatter$clearChunkCache();

    @Invoker("shapeOccludes")
    boolean antimatter$shapeOccludes(long pos1, BlockState state1, long pos2, BlockState state2, Direction direction);
}
