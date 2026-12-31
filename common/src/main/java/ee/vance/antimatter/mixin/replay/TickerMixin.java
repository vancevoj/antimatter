package ee.vance.antimatter.mixin.replay;

import ee.vance.antimatter.replay.Replay;
import ee.vance.antimatter.replay.ReplayHolder;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Trigger for client tickers: after a block entity's ticker ran, its cached entry checks its state fingerprint in
 * the next frame. Without this hook every cached block entity would need that check every frame.
 */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
public abstract class TickerMixin {
    @Shadow
    @Final
    private BlockEntity blockEntity;

    @Inject(require = 0, method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/BlockEntityTicker;tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;)V",
            shift = At.Shift.AFTER))
    private void antimatter$ticked(CallbackInfo ci) {
        Object entry = ((ReplayHolder) blockEntity).antimatter$replay();
        if (entry != null) {
            Replay.onTicked(entry);
        }
    }
}
