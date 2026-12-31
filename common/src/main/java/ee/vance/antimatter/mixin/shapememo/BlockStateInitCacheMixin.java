package ee.vance.antimatter.mixin.shapememo;

import ee.vance.antimatter.boot.ShapeMemo;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks the thread while a block state builds its cache (shapes, face support), the window the memo serves. */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateInitCacheMixin {
    @Inject(method = "initCache", at = @At("HEAD"))
    private void antimatter$enter(CallbackInfo ci) {
        ShapeMemo.enter();
    }

    @Inject(method = "initCache", at = @At("RETURN"))
    private void antimatter$exit(CallbackInfo ci) {
        ShapeMemo.exit();
    }
}
