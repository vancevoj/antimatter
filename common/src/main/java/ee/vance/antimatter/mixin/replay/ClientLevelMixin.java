package ee.vance.antimatter.mixin.replay;

import ee.vance.antimatter.replay.Replay;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Exact trigger: every client block change (own position and any position a cached renderer read). */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(require = 0, method = "sendBlockUpdated", at = @At("HEAD"))
    private void antimatter$blockChanged(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        Replay.onPosChanged(pos);
    }
}
