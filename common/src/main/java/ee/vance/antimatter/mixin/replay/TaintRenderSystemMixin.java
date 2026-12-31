package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.replay.Taint;
import org.joml.Matrix4f;
import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sentinel: a renderer that touches GL state or the view matrices draws outside the buffers we record. */
@Mixin(RenderSystem.class)
public abstract class TaintRenderSystemMixin {
    @Inject(require = 0, method = {"setShader", "setShaderTexture(ILnet/minecraft/resources/ResourceLocation;)V", "setShaderTexture(II)V", "enableBlend", "disableBlend",
            "enableDepthTest", "disableDepthTest", "depthMask", "depthFunc", "colorMask", "enableCull", "disableCull", "setShaderColor",
            "applyModelViewMatrix", "enablePolygonOffset", "disablePolygonOffset", "polygonOffset", "defaultBlendFunc",
            "blendFunc(Lcom/mojang/blaze3d/platform/GlStateManager$SourceFactor;Lcom/mojang/blaze3d/platform/GlStateManager$DestFactor;)V",
            "blendFunc(II)V", "blendFuncSeparate(Lcom/mojang/blaze3d/platform/GlStateManager$SourceFactor;Lcom/mojang/blaze3d/platform/GlStateManager$DestFactor;Lcom/mojang/blaze3d/platform/GlStateManager$SourceFactor;Lcom/mojang/blaze3d/platform/GlStateManager$DestFactor;)V",
            "blendFuncSeparate(IIII)V", "enableScissor", "disableScissor", "stencilFunc", "stencilMask", "stencilOp", "drawElements",
            "lineWidth", "setShaderFogStart", "setShaderFogEnd", "setShaderFogColor(FFFF)V", "setShaderLights", "setTextureMatrix",
            "resetTextureMatrix", "setProjectionMatrix"}, at = @At("HEAD"))
    private static void antimatter$gl(CallbackInfo ci) {
        if (Taint.on) {
            Taint.mark(Taint.GL);
        }
    }

    @ModifyReturnValue(require = 0, method = "getModelViewStack", at = @At("RETURN"))
    private static PoseStack antimatter$stack(PoseStack v) {
        if (Taint.on) {
            Taint.mark(Taint.CAMERA | Taint.UNKEYABLE);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = {"getModelViewMatrix", "getProjectionMatrix"}, at = @At("RETURN"))
    private static Matrix4f antimatter$view(Matrix4f v) {
        if (Taint.on) {
            Taint.mark(Taint.CAMERA | Taint.UNKEYABLE);
        }
        return v;
    }
}
