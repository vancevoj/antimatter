package ee.vance.antimatter.mixin.replay;

import ee.vance.antimatter.replay.Replay;
import ee.vance.antimatter.replay.ReplayHolder;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ledger slot on every block entity, plus the exact triggers that live on the block entity itself. */
@Mixin(BlockEntity.class)
public abstract class BlockEntityMixin implements ReplayHolder {
    @Unique
    private Object antimatter$entry;

    @Override
    public Object antimatter$replay() {
        return antimatter$entry;
    }

    @Override
    public void antimatter$replay(Object entry) {
        antimatter$entry = entry;
    }

    @Inject(require = 0, method = "setChanged()V", at = @At("TAIL"))
    private void antimatter$changed(CallbackInfo ci) {
        if (antimatter$entry != null) {
            Replay.onBlockEntityChanged((BlockEntity) (Object) this);
        }
    }

    @Inject(require = 0, method = "setBlockState", at = @At("TAIL"))
    private void antimatter$state(BlockState state, CallbackInfo ci) {
        if (antimatter$entry != null) {
            Replay.onBlockEntityChanged((BlockEntity) (Object) this);
        }
    }

    @Inject(require = 0, method = "loadWithComponents", at = @At("TAIL"))
    private void antimatter$load(CallbackInfo ci) {
        if (antimatter$entry != null) {
            Replay.onBlockEntityChanged((BlockEntity) (Object) this);
        }
    }

    @Inject(require = 0, method = "setRemoved", at = @At("HEAD"))
    private void antimatter$removed(CallbackInfo ci) {
        if (antimatter$entry != null) {
            Replay.onRemoved((BlockEntity) (Object) this);
        }
    }
}
