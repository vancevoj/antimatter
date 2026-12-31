package ee.vance.antimatter.mixin.simbe;

import ee.vance.antimatter.sim.BeDispatch;
import net.minecraft.server.level.ChunkHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.beDispatch: a chunk's ticket level (and so its full status) changed. */
@Mixin(ChunkHolder.class)
public abstract class ChunkHolderEpochMixin {
    @Inject(method = "setTicketLevel", at = @At("HEAD"))
    private void am$epoch(int level, CallbackInfo ci) {
        BeDispatch.epoch++;
    }
}
