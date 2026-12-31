package ee.vance.antimatter.mixin.chunkpace;

import net.minecraft.client.multiplayer.ChunkBatchSizeCalculator;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientPacketListener.class)
public interface BatchAccess {
    @Accessor("chunkBatchSizeCalculator")
    ChunkBatchSizeCalculator antimatter$batches();
}
