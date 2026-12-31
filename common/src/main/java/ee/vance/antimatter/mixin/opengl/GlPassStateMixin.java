package ee.vance.antimatter.mixin.opengl;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.GlCard;
import ee.vance.antimatter.modern.GlPasses;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Passes, clears and the way to the window with as few changes of the picture as possible (GlPasses). */
@Mixin(GlCommandEncoder.class)
abstract class GlPassStateMixin {
    @Inject(method = "createRenderPass", at = @At("HEAD"), cancellable = true)
    private void antimatter$pass(RenderPassDescriptor d, CallbackInfoReturnable<RenderPassBackend> ci) {
        if (!Feature.GL_LEAN.on()) return;
        RenderPassBackend pass = GlPasses.begin((GlCommandEncoder) (Object) this, d);
        if (pass == null) return;
        GlCard.drawing(d);
        ci.setReturnValue(pass);
    }

    /** After a pass the game goes back to the window's own framebuffer for a moment; nothing is ever drawn there. */
    @WrapOperation(method = {"createRenderPass", "submitRenderPass"}, at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;_glBindFramebuffer(II)V"))
    private void antimatter$stay(GlStateManager state, int target, int id, Operation<Void> original) {
        if (id != 0 || !Feature.GL_LEAN.on()) original.call(state, target, id);
    }

    @Inject(method = "clearColorTexture", at = @At("HEAD"), cancellable = true)
    private void antimatter$color(GpuTexture color, Vector4fc to, CallbackInfo ci) {
        antimatter$clear(color, to, null, 0, ci);
    }

    @Inject(method = "clearColorAndDepthTextures", at = @At("HEAD"), cancellable = true)
    private void antimatter$both(GpuTexture color, Vector4fc to, GpuTexture depth, double far, CallbackInfo ci) {
        antimatter$clear(color, to, depth, far, ci);
    }

    @Inject(method = "clearDepthTexture", at = @At("HEAD"), cancellable = true)
    private void antimatter$depth(GpuTexture depth, double far, CallbackInfo ci) {
        antimatter$clear(null, null, depth, far, ci);
    }

    private void antimatter$clear(GpuTexture color, Vector4fc to, GpuTexture depth, double far, CallbackInfo ci) {
        if (!Feature.GL_LEAN.on() || color != null && (color.usage() & GpuTexture.USAGE_CUBEMAP_COMPATIBLE) != 0) return;
        GlPasses.clear((GlCommandEncoder) (Object) this, (GlTexture) color, to, (GlTexture) depth, far);
        ci.cancel();
    }

    @Inject(method = "presentTexture", at = @At("HEAD"), cancellable = true)
    private void antimatter$present(long window, GpuTextureView view, int width, int height, CallbackInfo ci) {
        if (!Feature.GL_LEAN.on()) return;
        GlPasses.present((GlCommandEncoder) (Object) this, window, view, width, height);
        ci.cancel();
    }
}
