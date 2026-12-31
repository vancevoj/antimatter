package ee.vance.antimatter.plain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * When replaying geometry in Performance mode or using a shader pack, apply the camera rotation on the GPU.
 * For Minecraft's own picture the rotation must precede packing the normals into signed bytes. Changing that
 * order shifts the light on moving entities. Keep the same choice for lighting and vertices throughout a frame.
 */
@Mixin(LevelRenderer.class)
abstract class CameraMatrixMixin {
    @Shadow private ClientLevel level;
    /** The camera's rotation while it is out of the pose stack, null outside that part. */
    @Unique private PoseStack antimatter$view;
    @Unique private boolean antimatter$turnOnGpu;
    @Unique private Matrix3f antimatter$back;
    @Unique private static final Matrix4f antimatter$SAME = new Matrix4f();
    @Unique private static final Matrix3f antimatter$SAME3 = new Matrix3f();

    @WrapOperation(method = "renderLevel", at = {@At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Lighting;setupLevel(Lorg/joml/Matrix4f;)V"),
            @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Lighting;setupNetherLevel(Lorg/joml/Matrix4f;)V")})
    private void antimatter$light(Matrix4f view, Operation<Void> original) {
        antimatter$turnOnGpu = ee.vance.antimatter.plain.StillCamera.on()
                && (ee.vance.antimatter.early.Goal.FPS.equals(ee.vance.antimatter.core.Config.videoGoal)
                || ee.vance.antimatter.api.ShaderBridge.packActive());
        original.call(antimatter$turnOnGpu ? antimatter$SAME : view);
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=entities"))
    private void antimatter$out(PoseStack pose, float partial, long nanos, boolean outline, Camera camera, GameRenderer renderer, LightTexture light, Matrix4f projection, CallbackInfo ci) {
        if (!antimatter$turnOnGpu) return;
        PoseStack.Pose top = pose.last();
        PoseStack view = new PoseStack();
        view.last().pose().set(top.pose());
        view.last().normal().set(top.normal());
        antimatter$view = view;
        antimatter$back = new Matrix3f(RenderSystem.getInverseViewRotationMatrix());
        top.pose().identity();
        top.normal().identity();
        PoseStack stack = RenderSystem.getModelViewStack();
        stack.pushPose();
        stack.mulPoseMatrix(view.last().pose());
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setInverseViewRotationMatrix(antimatter$SAME3);
    }

    /** Terrain layers and clouds take the camera's matrix straight from the pose stack they are given. */
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderSectionLayer(Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;DDDLorg/joml/Matrix4f;)V"))
    private void antimatter$layer(LevelRenderer self, RenderType type, PoseStack pose, double x, double y, double z, Matrix4f projection, Operation<Void> original) {
        original.call(self, type, antimatter$view != null ? antimatter$view : pose, x, y, z, projection);
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderClouds(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;FDDD)V"))
    private void antimatter$clouds(LevelRenderer self, PoseStack pose, Matrix4f projection, float partial, double x, double y, double z, Operation<Void> original) {
        original.call(self, antimatter$view != null ? antimatter$view : pose, projection, partial, x, y, z);
    }

    /** The hand comes next and still turns its vertices itself. */
    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void antimatter$back(PoseStack pose, float partial, long nanos, boolean outline, Camera camera, GameRenderer renderer, LightTexture light, Matrix4f projection, CallbackInfo ci) {
        PoseStack view = antimatter$view;
        if (view == null) return;
        antimatter$view = null;
        pose.last().pose().set(view.last().pose());
        pose.last().normal().set(view.last().normal());
        RenderSystem.getModelViewStack().popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setInverseViewRotationMatrix(antimatter$back);
        if (level.effects().constantAmbientLight()) Lighting.setupNetherLevel(view.last().pose());
        else Lighting.setupLevel(view.last().pose());
    }
}
