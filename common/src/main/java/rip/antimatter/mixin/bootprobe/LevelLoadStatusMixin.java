package rip.antimatter.mixin.bootprobe;

import rip.antimatter.boot.BootClock;
import net.minecraft.client.multiplayer.LevelLoadStatusManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelLoadStatusManager.class)
public abstract class LevelLoadStatusMixin {
    @Inject(method = "levelReady", at = @At("RETURN"), require = 0)
    private void antimatter$ready(CallbackInfoReturnable<Boolean> cir) {
        // Not while a respawn or dimension change waits for its packet (the old level's status manager is still ready).
        if (cir.getReturnValueZ() && !rip.antimatter.join.JoinMarks.awaitingRespawnPacket()) {
            BootClock.world("client.levelReady");
        }
    }
}
