package ee.vance.antimatter.mixin.terrain;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.modern.WaterOrder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sorted, first or again: with the list that leaves undersides out, and remembered for the next time. */
@Mixin(MeshData.SortState.class)
public abstract class SortUndersidesMixin {
    @Inject(method = "buildSortedIndexBuffer", at = @At("HEAD"), cancellable = true)
    private void antimatter$both(ByteBufferBuilder target, VertexSorting sorting, CallbackInfoReturnable<ByteBufferBuilder.Result> ci) {
        MeshData.SortState s = (MeshData.SortState) (Object) this;
        if (s.antimatter$undersides != null || sorting instanceof WaterOrder) ci.setReturnValue(WaterOrder.write(s, target, sorting));
        else WaterOrder.forget(s);
    }
}
