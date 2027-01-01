package ee.vance.antimatter.mixin.chunkpace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.chunks.ChunkPace;
import ee.vance.antimatter.chunks.ChunkPackets;
import ee.vance.antimatter.chunks.ChunkTask;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.util.thread.BlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** chunks.pace, see {@link ChunkPace}: chunks can be told from everything else that waits for the game's thread. */
@Mixin(PacketUtils.class)
abstract class PacketLineMixin {
    @WrapOperation(method = "ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/thread/BlockableEventLoop;executeIfPossible(Ljava/lang/Runnable;)V"))
    private static void antimatter$chunk(BlockableEventLoop<?> line, Runnable handle, Operation<Void> original, @Local(argsOnly = true) Packet<?> packet) {
        if (line instanceof Minecraft && ChunkPackets.chunk(packet)) {
            ChunkPace.came();
            original.call(line, new ChunkTask(handle));
        } else {
            original.call(line, handle);
        }
    }
}
