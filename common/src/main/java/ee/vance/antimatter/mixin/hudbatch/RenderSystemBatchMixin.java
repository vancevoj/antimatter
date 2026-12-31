package ee.vance.antimatter.mixin.hudbatch;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.hud.SpriteBatch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

/**
 * Flush points of the HUD sprite batch in RenderSystem: what the queued draw reads at draw time (shader, shader
 * texture 0 to 11, shader color, model view and projection matrices). A set to the value already in place keeps the
 * queue; any other value draws it first.
 */
@Mixin(value = RenderSystem.class, remap = false)
public abstract class RenderSystemBatchMixin {
    @Inject(method = "_setShaderColor", at = @At("HEAD"))
    private static void antimatter$color(float r, float g, float b, float a, CallbackInfo ci) {
        if (SpriteBatch.pending()) {
            float[] c = RenderSystem.getShaderColor();
            if (c[0] != r || c[1] != g || c[2] != b || c[3] != a) {
                SpriteBatch.flush();
            }
        }
    }

    @Inject(method = "_setShaderTexture(ILnet/minecraft/resources/ResourceLocation;)V", at = @At("HEAD"))
    private static void antimatter$textureByName(int unit, ResourceLocation location, CallbackInfo ci) {
        if (SpriteBatch.pending() && RenderSystem.isOnRenderThread()
                && RenderSystem.getShaderTexture(unit) != Minecraft.getInstance().getTextureManager().getTexture(location).getId()) {
            SpriteBatch.flush();
        }
    }

    @Inject(method = "_setShaderTexture(II)V", at = @At("HEAD"))
    private static void antimatter$textureById(int unit, int id, CallbackInfo ci) {
        if (SpriteBatch.pending() && RenderSystem.getShaderTexture(unit) != id) {
            SpriteBatch.flush();
        }
    }

    @Inject(method = "setShader", at = @At("HEAD"))
    private static void antimatter$shader(Supplier<ShaderInstance> shader, CallbackInfo ci) {
        if (SpriteBatch.pending() && RenderSystem.isOnRenderThread() && shader.get() != RenderSystem.getShader()) {
            SpriteBatch.flush();
        }
    }

    @Inject(method = "setProjectionMatrix", at = @At("HEAD"))
    private static void antimatter$projection(Matrix4f m, VertexSorting sorting, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = {"applyModelViewMatrix", "restoreProjectionMatrix", "setTextureMatrix", "resetTextureMatrix"}, at = @At("HEAD"))
    private static void antimatter$matrices(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "flipFrame", at = @At("HEAD"))
    private static void antimatter$frameEnd(long window, CallbackInfo ci) {
        SpriteBatch.flush();
    }
}
