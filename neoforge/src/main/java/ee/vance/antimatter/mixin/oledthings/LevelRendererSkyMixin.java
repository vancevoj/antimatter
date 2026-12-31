package ee.vance.antimatter.mixin.oledthings;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.oled.OledSky;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The sky, cloud and weather calls of the world pass (see {@link OledSky}). */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererSkyMixin {
    @com.llamalad7.mixinextras.injector.v2.WrapWithCondition(method = "renderSky", require = 0,
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/BufferUploader;drawWithShader(Lcom/mojang/blaze3d/vertex/MeshData;)V"))
    private boolean antimatter$skyQuad(com.mojang.blaze3d.vertex.MeshData mesh) {
        if (!OledSky.outside(mesh)) return true;
        mesh.close();
        return false;
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;setupRender(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;ZZ)V"))
    private void antimatter$oledSetup(LevelRenderer self, Camera camera, Frustum frustum, boolean captured, boolean spectator, Operation<Void> original) {
        OledSky.frustum(frustum, captured);
        original.call(self, camera, frustum, captured, spectator);
        ee.vance.antimatter.oled.OledView.afterSetup(self);
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderSky(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;FLnet/minecraft/client/Camera;ZLjava/lang/Runnable;)V"))
    private void antimatter$oledSky(LevelRenderer self, Matrix4f frustumMatrix, Matrix4f projection, float partialTick, Camera camera,
                                    boolean foggy, Runnable fog, Operation<Void> original) {
        OledSky.sky(original, new Object[]{self, frustumMatrix, projection, partialTick, camera, foggy, fog});
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/client/ClientHooks;dispatchRenderStage(Lnet/neoforged/neoforge/client/event/RenderLevelStageEvent$Stage;Lnet/minecraft/client/renderer/LevelRenderer;Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;ILnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;)V",
            ordinal = 0))
    private void antimatter$oledSkyStage(RenderLevelStageEvent.Stage stage, LevelRenderer lr, PoseStack pose, Matrix4f mv, Matrix4f proj, int ticks,
                                         Camera camera, Frustum frustum, Operation<Void> original) {
        Object[] args = {stage, lr, pose, mv, proj, ticks, camera, frustum};
        if (stage != RenderLevelStageEvent.Stage.AFTER_SKY || !OledSky.holdStage(original, args)) {
            original.call(args);
        }
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;compileSections(Lnet/minecraft/client/Camera;)V", shift = At.Shift.AFTER))
    private void antimatter$oledDecide(DeltaTracker deltaTracker, boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer,
                                       LightTexture lightTexture, Matrix4f frustumMatrix, Matrix4f projectionMatrix, CallbackInfo ci) {
        var p = camera.getPosition();
        OledSky.decide((LevelRenderer) (Object) this, p.x, p.y, p.z);
        ee.vance.antimatter.oled.IndoorView.decided((LevelRenderer) (Object) this, camera);
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderClouds(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;FDDD)V"))
    private void antimatter$oledClouds(LevelRenderer self, PoseStack pose, Matrix4f frustumMatrix, Matrix4f projection, float partialTick,
                                       double x, double y, double z, Operation<Void> original) {
        if (OledSky.clouds()) {
            original.call(self, pose, frustumMatrix, projection, partialTick, x, y, z);
        }
    }

    /** The visible list is refilled: walks keyed on it (OledView) must run again. */
    @Inject(method = "applyFrustum", at = @At("HEAD"))
    private void antimatter$oledRefill(CallbackInfo ci) {
        ee.vance.antimatter.frame.VisibleSections.refilled();
    }

    @Inject(method = "renderSnowAndRain", at = @At("HEAD"))
    private void antimatter$oledRain(LightTexture lightTexture, float partialTick, double camX, double camY, double camZ, CallbackInfo ci) {
        OledSky.rainBegin(camY, camZ);
    }

    @WrapOperation(method = "renderSnowAndRain", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I"))
    private int antimatter$oledRainColumn(Level level, Heightmap.Types type, int x, int z, Operation<Integer> original) {
        return OledSky.rainColumn(x, z, original.call(level, type, x, z));
    }
}
