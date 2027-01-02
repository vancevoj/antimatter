package rip.antimatter.mixin.hiddenland;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.state.LevelRenderState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rip.antimatter.modern.Fog;
import rip.antimatter.modern.HiddenLand;

/** Sections nobody can see stay out of the list of draws. */
@Mixin(LevelRenderer.class)
abstract class ListHiddenMixin {
    @Shadow private ClientLevel level;
    @Shadow @Final private LevelRenderState levelRenderState;

    @Shadow
    private boolean doesMobEffectBlockSky(Camera camera) {
        throw new AssertionError();
    }

    /** Everything that is seen in this frame has been read, and nothing is drawn yet, not even the empty picture. */
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;addMainPass(Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;Lnet/minecraft/client/renderer/culling/Frustum;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;ZLnet/minecraft/client/renderer/state/LevelRenderState;Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/util/profiling/ProfilerFiller;)V"))
    private void antimatter$decide(CallbackInfo ci, @Local(argsOnly = true) Camera camera, @Local(argsOnly = true) Vector4f colour, @Local(argsOnly = true, ordinal = 1) boolean wanted) {
        // as addSkyPass asks
        boolean sky = wanted && camera.getFluidInCamera() != FogType.POWDER_SNOW && camera.getFluidInCamera() != FogType.LAVA && !doesMobEffectBlockSky(camera)
                && levelRenderState.skyRenderState.skybox != DimensionType.Skybox.NONE;
        HiddenLand.begin(Fog.take(levelRenderState, level, sky, colour));
    }

    @ModifyExpressionValue(method = "prepareChunkRenders", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;getSectionMesh()Lnet/minecraft/client/renderer/chunk/SectionMesh;"))
    private SectionMesh antimatter$shown(SectionMesh mesh, @Local SectionRenderDispatcher.RenderSection section) {
        return HiddenLand.shown(section, mesh);
    }
}
