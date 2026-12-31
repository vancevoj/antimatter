package ee.vance.antimatter.plain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.mesher.ExtRecorder;
import ee.vance.antimatter.terrain.ExtVertex;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/**
 * The game's own section compile (the fast one is off, or checks itself) records which block wrote each quad, for the
 * extended terrain vertex of a shader pack: mixin/shaders/ShadersSectionCompilerMixin for this version, where the
 * rebuild task does the work. Nothing is recorded unless a pack asked for it.
 */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$RebuildTask")
abstract class PackRebuildMixin {
    @Inject(method = "compile", at = @At("HEAD"))
    private void antimatter$extBegin(CallbackInfoReturnable<SectionCompiler.Results> cir) { ExtRecorder.begin(); }

    @Inject(method = "compile", at = @At("RETURN"))
    private void antimatter$extEnd(CallbackInfoReturnable<SectionCompiler.Results> cir) { ExtRecorder.end(); }

    @WrapOperation(method = "compile", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;beginLayer(Lcom/mojang/blaze3d/vertex/BufferBuilder;)V"))
    private void antimatter$extLayer(SectionRenderDispatcher.RenderSection section, BufferBuilder bb, Operation<Void> original) {
        original.call(section, bb);
        ExtRecorder r = ExtRecorder.current();
        if (r != null) r.track(bb);
    }

    @WrapOperation(method = "compile", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderLiquid(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)V"))
    private void antimatter$extLiquid(BlockRenderDispatcher dispatcher, BlockPos pos, BlockAndTintGetter level, VertexConsumer consumer, BlockState state, FluidState fluid, Operation<Void> original) {
        ExtRecorder r = ExtRecorder.current();
        if (r != null) r.snap();
        original.call(dispatcher, pos, level, consumer, state, fluid);
        if (r != null) r.commit(pos.getX(), pos.getY(), pos.getZ(), state, true, level, pos);
    }

    @WrapOperation(method = "compile", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderBatched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;Lnet/minecraftforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V"))
    private void antimatter$extBlock(BlockRenderDispatcher dispatcher, BlockState state, BlockPos pos, BlockAndTintGetter level, PoseStack pose, VertexConsumer consumer, boolean checkSides, RandomSource random, net.minecraftforge.client.model.data.ModelData data, RenderType type,
                                     Operation<Void> original, @Local Set<RenderType> begun, @Local(argsOnly = true) SectionBufferBuilderPack pack) {
        ExtRecorder r = ExtRecorder.current();
        if (r != null) r.snap();
        original.call(dispatcher, state, pos, level, pose, consumer, checkSides, random, data, type);
        if (r == null) return;
        RenderType moved = r.movedLayer(state);
        if (!r.commit(pos.getX(), pos.getY(), pos.getZ(), state, false, level, pos, moved != null ? ExtVertex.MOVED : 0) || moved == null) return;
        // the pack draws this block in another layer: the same quads again, as a copy there
        BufferBuilder target = pack.builder(moved);
        if (begun.add(moved)) target.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        r.track(target);
        r.snap();
        original.call(dispatcher, state, pos, level, pose, target, checkSides, random, data, type);
        r.commit(pos.getX(), pos.getY(), pos.getZ(), state, false, level, pos, ExtVertex.MOVED_COPY);
    }

    @WrapOperation(method = "compile", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/BufferBuilder;endOrDiscardIfEmpty()Lcom/mojang/blaze3d/vertex/MeshData;"))
    private MeshData antimatter$extBuild(BufferBuilder bb, Operation<MeshData> original) {
        MeshData mesh = original.call(bb);
        ExtRecorder r = ExtRecorder.current();
        if (r != null) r.attach(bb, mesh);
        return mesh;
    }
}
