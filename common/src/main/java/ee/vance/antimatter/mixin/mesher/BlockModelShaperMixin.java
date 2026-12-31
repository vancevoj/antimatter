package ee.vance.antimatter.mixin.mesher;

import ee.vance.antimatter.mesher.StateInfo;
import net.minecraft.client.renderer.block.BlockModelShaper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** New block models (resource reload): every cached per-state fact is stale. */
@Mixin(BlockModelShaper.class)
abstract class BlockModelShaperMixin {
    @Inject(method = "replaceCache", at = @At("RETURN"))
    private void antimatter$newModels(CallbackInfo ci) {
        StateInfo.invalidateAll();
    }
}
