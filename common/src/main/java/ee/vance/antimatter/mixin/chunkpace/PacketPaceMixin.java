package ee.vance.antimatter.mixin.chunkpace;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.chunks.ChunkPace;
import ee.vance.antimatter.chunks.ChunkPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketProcessor;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Queue;

/** chunks.pace, see {@link ChunkPace}. The game's own server has a processor of packets as well: it stays as it is. */
@Mixin(PacketProcessor.class)
abstract class PacketPaceMixin {
    @Inject(method = "scheduleIfPossible(Lnet/minecraft/network/PacketListener;Lnet/minecraft/network/protocol/Packet;)V", at = @At(value = "INVOKE", target = "Ljava/util/Queue;add(Ljava/lang/Object;)Z"))
    private void antimatter$came(PacketListener listener, Packet<?> packet, CallbackInfo ci) {
        if (ChunkPackets.chunk(packet)) ChunkPace.came();
    }

    @Inject(method = "processQueuedPackets", at = @At("HEAD"))
    private void antimatter$begin(CallbackInfo ci) {
        if (!RenderSystem.isOnRenderThread()) return;
        Minecraft mc = Minecraft.getInstance();
        long pause = ChunkPace.begin(mc.gui.screen() instanceof LevelLoadingScreen);
        var listener = mc.getConnection();
        if (pause > 0 && listener != null) listener.chunkBatchSizeCalculator.chunkBatchStartTime += pause;
    }

    @WrapOperation(method = "processQueuedPackets", at = @At(value = "INVOKE", target = "Ljava/util/Queue;isEmpty()Z"))
    private boolean antimatter$enough(Queue<?> queue, Operation<Boolean> empty) {
        if (empty.call(queue)) return true;
        if (!RenderSystem.isOnRenderThread()) return false;
        // NeoForge puts packets of a kind of its own into the same line
        if (!((Object) queue.peek() instanceof PacketProcessor.ListenerAndPacket<?> next) || !ChunkPackets.chunk(next.packet())) return false;
        if (ChunkPace.enough()) return true;
        ChunkPace.taken();
        return false;
    }
}
