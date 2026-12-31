package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The sorted order of a water section learns which faces are undersides before its list is written. */
@Mixin(MeshData.class)
public abstract class MeshUndersidesMixin {
    @WrapOperation(method = "sortQuads", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/MeshData$SortState;buildSortedIndexBuffer(Lcom/mojang/blaze3d/vertex/ByteBufferBuilder;Lcom/mojang/blaze3d/vertex/VertexSorting;)Lcom/mojang/blaze3d/vertex/ByteBufferBuilder$Result;"))
    private ByteBufferBuilder.Result antimatter$undersides(MeshData.SortState state, ByteBufferBuilder target, VertexSorting sorting, Operation<ByteBufferBuilder.Result> original) {
        state.antimatter$undersides = ((MeshData) (Object) this).antimatter$undersides;
        return original.call(state, target, sorting);
    }
}
