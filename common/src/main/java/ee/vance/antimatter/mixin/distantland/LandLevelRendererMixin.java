package ee.vance.antimatter.mixin.distantland;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.land.LandHooks;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Distant land is made ready before the first layer of solid blocks (a shader pack draws it there) and drawn after the third and last. */
@Mixin(LevelRenderer.class)
abstract class LandLevelRendererMixin {
    @Shadow @Final private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderSectionLayer(Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;DDDLorg/joml/Matrix4f;)V"), require = 0)
    private void antimatter$prepareLand(com.mojang.blaze3d.vertex.PoseStack pose, float partial, long limit, boolean outline, Camera camera, GameRenderer game, LightTexture light, Matrix4f projection, CallbackInfo ci) {
        if (Feature.DISTANT_LAND.on()) LandHooks.prepare(camera, pose.last().pose(), projection, visibleSections);
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 2, shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderSectionLayer(Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;DDDLorg/joml/Matrix4f;)V"), require = 0)
    private void antimatter$land(com.mojang.blaze3d.vertex.PoseStack pose, float partial, long limit, boolean outline, Camera camera, GameRenderer game, LightTexture light, Matrix4f projection, CallbackInfo ci) {
        if (Feature.DISTANT_LAND.on()) LandHooks.draw();
    }
}
