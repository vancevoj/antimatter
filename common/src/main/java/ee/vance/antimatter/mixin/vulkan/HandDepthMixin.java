package ee.vance.antimatter.mixin.vulkan;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;

/** gpu.stops: the depth is emptied by the pass that draws the hand, not by a command of its own that the whole graphics card waits for. */
@Mixin(GameRenderer.class)
abstract class HandDepthMixin {
    /** The depth that still has to be emptied. */
    @Unique private GpuTexture antimatter$depth;

    @WrapOperation(method = "render3dHud", at = @At(value = "INVOKE", ordinal = 0, target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;clearDepthTexture(Lcom/mojang/renderpearl/api/textures/GpuTexture;D)V"))
    private void antimatter$later(CommandEncoder encoder, GpuTexture depth, double value, Operation<Void> game) {
        if (Feature.GPU_STOPS.on() && value == 0.0) antimatter$depth = depth;
        else game.call(encoder, depth, value);
    }

    @WrapOperation(method = "render3dHud", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V"))
    private void antimatter$hand(GameRenderer self, CameraRenderState camera, PlayerRenderState player, GpuTextureView view, Operation<Void> game) {
        game.call(self, camera, player, view);
        if (antimatter$depth != null) RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(antimatter$depth, 0.0);
        antimatter$depth = null;
    }

    @WrapOperation(method = "renderItemInHand", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/pipeline/RenderPassLayout;Lcom/mojang/renderpearl/api/textures/GpuTextureView;[Lcom/mojang/renderpearl/api/textures/GpuTextureView;)Lcom/mojang/renderpearl/api/commands/RenderPass;"))
    private RenderPass antimatter$empty(CommandEncoder encoder, Supplier<String> label, RenderPassLayout layout, GpuTextureView colour, GpuTextureView[] more, Operation<RenderPass> game) {
        if (antimatter$depth == null || more.length != 1) return game.call(encoder, label, layout, colour, more);
        antimatter$depth = null;
        return encoder.createRenderPass(label, layout, colour, Optional.empty(), more[0], OptionalDouble.of(0.0));
    }
}
