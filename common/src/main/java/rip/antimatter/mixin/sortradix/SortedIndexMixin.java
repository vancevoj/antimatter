package rip.antimatter.mixin.sortradix;

import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.blaze3d.vertex.VertexFormat.IndexType;
import rip.antimatter.core.Feature;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;


/** Sorted texts and blended models: the six corner numbers of a face are written at once instead of one by one through a function. */
@Mixin(MeshData.SortState.class)
abstract class SortedIndexMixin {
    @Shadow @Final private CompactVectorArray centroids;
    @Shadow @Final private IndexType indexType;

    @Inject(method = "buildSortedIndexBuffer", at = @At("HEAD"), cancellable = true)
    private void antimatter$atOnce(ByteBufferBuilder target, VertexSorting sorting, CallbackInfoReturnable<ByteBufferBuilder.Result> ci) {
        if (!Feature.SORT_RADIX.on()) return;
        int[] order = sorting.sort(centroids);
        long p = target.reserve(order.length * 6 * indexType.bytes);
        if (indexType == IndexType.SHORT) {
            for (int i : order) {
                short a = (short) (i * 4);
                MemoryUtil.memPutShort(p, a);
                MemoryUtil.memPutShort(p + 2, (short) (a + 1));
                MemoryUtil.memPutShort(p + 4, (short) (a + 2));
                MemoryUtil.memPutShort(p + 6, (short) (a + 2));
                MemoryUtil.memPutShort(p + 8, (short) (a + 3));
                MemoryUtil.memPutShort(p + 10, a);
                p += 12;
            }
        } else {
            for (int i : order) {
                int a = i * 4;
                MemoryUtil.memPutInt(p, a);
                MemoryUtil.memPutInt(p + 4, a + 1);
                MemoryUtil.memPutInt(p + 8, a + 2);
                MemoryUtil.memPutInt(p + 12, a + 2);
                MemoryUtil.memPutInt(p + 16, a + 3);
                MemoryUtil.memPutInt(p + 20, a);
                p += 24;
            }
        }
        ci.setReturnValue(target.build());
    }
}
