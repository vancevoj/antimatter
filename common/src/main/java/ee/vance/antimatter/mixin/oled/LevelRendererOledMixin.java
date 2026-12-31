package ee.vance.antimatter.mixin.oled;

import ee.vance.antimatter.terrain.Oled;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** OLED world: the predicted view and builds ahead of it before vanilla schedules this frame's builds; holes counted after. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererOledMixin {
    @Shadow
    @Final
    private SectionOcclusionGraph sectionOcclusionGraph;
    @Shadow
    private ViewArea viewArea;
    @Shadow
    private ClientLevel level;
    @Shadow
    @Final
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;
    @Shadow
    private SectionRenderDispatcher sectionRenderDispatcher;

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void antimatter$oledFrame(DeltaTracker deltaTracker, boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer,
                                      LightTexture lightTexture, Matrix4f frustumMatrix, Matrix4f projectionMatrix, CallbackInfo ci) {
        Oled.frame(camera, projectionMatrix, level);
    }

    @Inject(method = "setupRender", at = @At("HEAD"))
    private void antimatter$oledView(Camera camera, Frustum frustum, boolean hasCapturedFrustum, boolean isSpectator, CallbackInfo ci) {
        Oled.view(frustum);
    }

    @Inject(method = "compileSections", at = @At("HEAD"))
    private void antimatter$oledWake(Camera camera, CallbackInfo ci) {
        Oled.wake(sectionOcclusionGraph, visibleSections, viewArea, level, sectionRenderDispatcher);
    }

    @Inject(method = "compileSections", at = @At("RETURN"))
    private void antimatter$oledCount(Camera camera, CallbackInfo ci) {
        Oled.count(visibleSections, level);
    }

    @Inject(method = "applyFrustum", at = @At("HEAD"))
    private void antimatter$oledRefill(CallbackInfo ci) {
        ee.vance.antimatter.frame.VisibleSections.refilled();
    }

    @Inject(method = "allChanged", at = @At("RETURN"))
    private void antimatter$oledFill(CallbackInfo ci) {
        Oled.fill("full reload");
    }
}
