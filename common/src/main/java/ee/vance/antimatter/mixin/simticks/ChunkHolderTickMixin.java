package ee.vance.antimatter.mixin.simticks;

import ee.vance.antimatter.sim.ChunkTick;
import net.minecraft.server.level.ChunkHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.chunkTick: every write of a holder's ticking future moves the epoch of the ticking chunk list. */
@Mixin(ChunkHolder.class)
public abstract class ChunkHolderTickMixin {
    @Inject(method = "updateFutures", at = @At(value = "FIELD", target = "Lnet/minecraft/server/level/ChunkHolder;tickingChunkFuture:Ljava/util/concurrent/CompletableFuture;", opcode = org.objectweb.asm.Opcodes.PUTFIELD, shift = At.Shift.AFTER))
    private void am$epoch(CallbackInfo ci) {
        ChunkTick.futureEpoch++;
    }
}
