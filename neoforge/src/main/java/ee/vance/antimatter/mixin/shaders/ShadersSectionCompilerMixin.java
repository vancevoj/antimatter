package ee.vance.antimatter.mixin.shaders;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.mesher.ExtRecorder;
import ee.vance.antimatter.terrain.ExtVertex;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/**
 * Vanilla's section compile (when the fast mesher is off or checks itself) records which block wrote each quad, for
 * the extended terrain vertex of a shader pack. Nothing is recorded unless a pack asked for it.
 */
@Mixin(SectionCompiler.class)
abstract class ShadersSectionCompilerMixin {
    private static final String COMPILE = "compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderChunkRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;";

    @Inject(method = COMPILE, at = @At("HEAD"))
    private void antimatter$extBegin(CallbackInfoReturnable<SectionCompiler.Results> cir) {
        ExtRecorder.begin();
    }

    @Inject(method = COMPILE, at = @At("RETURN"))
    private void antimatter$extEnd(CallbackInfoReturnable<SectionCompiler.Results> cir) {
        ExtRecorder.end();
    }

    @WrapOperation(method = COMPILE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/SectionCompiler;getOrBeginLayer(Ljava/util/Map;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;Lnet/minecraft/client/renderer/RenderType;)Lcom/mojang/blaze3d/vertex/BufferBuilder;"))
    private BufferBuilder antimatter$extLayer(SectionCompiler self, Map<RenderType, BufferBuilder> map, SectionBufferBuilderPack pack, RenderType type,
                                              Operation<BufferBuilder> original) {
        BufferBuilder bb = original.call(self, map, pack, type);
        ExtRecorder r = ExtRecorder.current();
        if (r != null) {
            r.track(bb);
        }
        return bb;
    }

    @WrapOperation(method = COMPILE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderLiquid(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)V"))
    private void antimatter$extLiquid(BlockRenderDispatcher dispatcher, BlockPos pos, BlockAndTintGetter level, VertexConsumer consumer, BlockState state,
                                      FluidState fluid, Operation<Void> original) {
        ExtRecorder r = ExtRecorder.current();
        if (r != null) {
            r.snap();
        }
        original.call(dispatcher, pos, level, consumer, state, fluid);
        if (r != null) {
            r.commit(pos.getX(), pos.getY(), pos.getZ(), state, true, level, pos);
        }
    }

    @WrapOperation(method = COMPILE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderBatched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;Lnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V"))
    private void antimatter$extBlock(BlockRenderDispatcher dispatcher, BlockState state, BlockPos pos, BlockAndTintGetter level, PoseStack poseStack,
                                     VertexConsumer consumer, boolean checkSides, RandomSource random, ModelData data, RenderType type, Operation<Void> original,
                                     @Local Map<RenderType, BufferBuilder> layers, @Local(argsOnly = true) SectionBufferBuilderPack pack) {
        ExtRecorder r = ExtRecorder.current();
        if (r != null) {
            r.snap();
        }
        original.call(dispatcher, state, pos, level, poseStack, consumer, checkSides, random, data, type);
        if (r != null) {
            RenderType moved = r.movedLayer(state);
            if (r.commit(pos.getX(), pos.getY(), pos.getZ(), state, false, level, pos, moved != null ? ExtVertex.MOVED : 0) && moved != null) {
                // the pack draws this block in another layer: the same quads again (renderBatched reseeds from the
                // block's seed), as a copy there
                BufferBuilder target = ((ShadersSectionCompilerInvoker) this).antimatter$getOrBeginLayer(layers, pack, moved);
                r.track(target);
                r.snap();
                original.call(dispatcher, state, pos, level, poseStack, target, checkSides, random, data, type);
                r.commit(pos.getX(), pos.getY(), pos.getZ(), state, false, level, pos, ExtVertex.MOVED_COPY);
            }
        }
    }

    @WrapOperation(method = COMPILE, at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/BufferBuilder;build()Lcom/mojang/blaze3d/vertex/MeshData;"))
    private MeshData antimatter$extBuild(BufferBuilder bb, Operation<MeshData> original) {
        MeshData md = original.call(bb);
        ExtRecorder r = ExtRecorder.current();
        if (r != null) {
            r.attach(bb, md);
        }
        return md;
    }
}
