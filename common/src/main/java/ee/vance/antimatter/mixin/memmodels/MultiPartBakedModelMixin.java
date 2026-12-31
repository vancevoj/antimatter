package ee.vance.antimatter.mixin.memmodels;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.resources.model.MultiPartBakedModel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.BitSet;
import java.util.Collections;
import java.util.Map;

/** A multipart model shared by many states gets a synchronized view of its own selector cache (same map inside). */
@Mixin(MultiPartBakedModel.class)
public abstract class MultiPartBakedModelMixin {
    @Shadow
    @Final
    @Mutable
    private Map<BlockState, BitSet> selectorCache;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$syncCache(CallbackInfo ci) {
        if (Feature.MEM_MULTIPART.on()) {
            this.selectorCache = Collections.synchronizedMap(this.selectorCache);
        }
    }
}
