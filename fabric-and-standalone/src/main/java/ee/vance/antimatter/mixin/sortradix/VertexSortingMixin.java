package ee.vance.antimatter.mixin.sortradix;

import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.fx.RadixSort;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Every distance sorting gets the linear-time sort in front of vanilla's (see {@link RadixSort}). */
@Mixin(VertexSorting.class)
public interface VertexSortingMixin {
    @Inject(method = "byDistance(Lcom/mojang/blaze3d/vertex/VertexSorting$DistanceFunction;)Lcom/mojang/blaze3d/vertex/VertexSorting;", at = @At("RETURN"), cancellable = true)
    private static void antimatter$radix(VertexSorting.DistanceFunction fn, CallbackInfoReturnable<VertexSorting> cir) {
        VertexSorting vanilla = cir.getReturnValue();
        if (vanilla != null && fn != null) {
            cir.setReturnValue(RadixSort.wrap(fn, vanilla));
        }
    }
}
