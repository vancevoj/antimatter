package ee.vance.antimatter.mixin.memstates;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.StateShare;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** States with equal caches hold one cache object (StateShare.cache). */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateBaseMixin {
    @Inject(method = "initCache", at = @At("RETURN"))
    private void antimatter$shareCache(CallbackInfo ci) {
        if (!Feature.MEM_STATES.on()) {
            return;
        }
        try {
            StateShare.shareCache(this);
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_STATES, t);
        }
    }
}
