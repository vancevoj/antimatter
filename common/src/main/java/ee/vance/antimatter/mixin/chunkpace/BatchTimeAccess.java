package ee.vance.antimatter.mixin.chunkpace;

import net.minecraft.client.multiplayer.ChunkBatchSizeCalculator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ChunkBatchSizeCalculator.class)
public interface BatchTimeAccess {
    @Accessor("chunkBatchStartTime")
    long antimatter$start();

    @Accessor("chunkBatchStartTime")
    void antimatter$start(long at);
}
