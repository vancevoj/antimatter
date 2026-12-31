package ee.vance.antimatter.mixin.vulkan;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline;
import ee.vance.antimatter.modern.Repeats;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Every pipeline keeps the number of its layout (Repeats). */
@Mixin(VulkanRenderPipeline.class)
abstract class PipelineLayoutMixin implements Repeats.Layout {
    @Unique private int antimatter$layout;

    @Override
    public int antimatter$layout() {
        return antimatter$layout;
    }

    @ModifyReturnValue(method = "compile", at = @At("RETURN"))
    private static VulkanRenderPipeline antimatter$number(VulkanRenderPipeline made, VulkanDevice device, CompiledRenderPipeline.CreateInfo info) {
        ((PipelineLayoutMixin) (Object) made).antimatter$layout = Repeats.layout(info);
        return made;
    }
}
