package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import ee.vance.antimatter.modern.Direct;
import ee.vance.antimatter.modern.SectionDraws;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Our lists of land may be written by the CPU into the frame itself (Direct). */
@Mixin(ChunkSectionsToRender.DrawIndirect.class)
abstract class DirectDrawsMixin {
    @ModifyExpressionValue(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;pipeline(ZZZZLnet/minecraft/client/renderer/oit/OitStage;Z)Lcom/mojang/blaze3d/pipeline/RenderPipeline;"))
    private RenderPipeline antimatter$pipeline(RenderPipeline game) {
        return SectionDraws.direct((ChunkSectionsToRender) (Object) this) ? Direct.ours(game) : game;
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/RenderPass;drawIndexedIndirect(Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;I)V"))
    private void antimatter$direct(RenderPass pass, GpuBufferSlice list, int count, Operation<Void> original) {
        if (SectionDraws.direct((ChunkSectionsToRender) (Object) this)) SectionDraws.draw(pass, list, count);
        else original.call(pass, list, count);
    }
}
