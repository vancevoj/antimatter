package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import java.util.List;
import java.util.SortedSet;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.replay.Replay;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import ee.vance.antimatter.replay.Taint;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Frame begin, the draw anchor, invalidation on full reloads, and the light-read sentinel. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Inject(require = 0, method = "renderLevel", at = @At("HEAD"))
    private void antimatter$begin(DeltaTracker deltaTracker, boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer,
                                  LightTexture lightTexture, Matrix4f frustumMatrix, Matrix4f projectionMatrix, CallbackInfo ci) {
        Replay.beginFrame(camera);
    }

    /** Second checkPoseStack: right after both block entity loops, right before vanilla flushes the fixed sheets. */
    @Inject(require = 0, method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;checkPoseStack(Lcom/mojang/blaze3d/vertex/PoseStack;)V", ordinal = 1))
    private void antimatter$anchor(DeltaTracker deltaTracker, boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer,
                                   LightTexture lightTexture, Matrix4f frustumMatrix, Matrix4f projectionMatrix, CallbackInfo ci) {
        Replay.anchor();
    }

    @Shadow
    @Final
    private Long2ObjectMap<SortedSet<BlockDestructionProgress>> destructionProgress;

    /**
     * Optional (not a proof hook): section fast pass over the vanilla block entity loop. Wraps the loop's iterator, which
     * vanilla only asks for after its own isEmpty test, so the thousands of sections without block entities pay nothing.
     */
    @WrapOperation(require = 0, method = "renderLevel", at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;", ordinal = 0),
            slice = @org.spongepowered.asm.mixin.injection.Slice(from = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$CompiledSection;getRenderableBlockEntities()Ljava/util/List;")))
    private java.util.Iterator<BlockEntity> antimatter$optFastPass(List<BlockEntity> list, Operation<java.util.Iterator<BlockEntity>> original) {
        return original.call(Replay.fastPass(list, destructionProgress));
    }

    @Inject(require = 0, method = "allChanged", at = @At("HEAD"))
    private void antimatter$allChanged(CallbackInfo ci) {
        Replay.clearAll();
    }

    @Inject(require = 0, method = "setLevel", at = @At("HEAD"))
    private void antimatter$setLevel(ClientLevel level, CallbackInfo ci) {
        Replay.clearAll();
    }

    /** Hot on chunk-compile threads too: no allocation, one static test. */
    @ModifyReturnValue(require = 0, method = "getLightColor(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)I",
            at = @At("RETURN"))
    private static int antimatter$lightRead(int light, @Local(argsOnly = true) BlockPos pos) {
        if (Taint.on) {
            Taint.lightRead(pos);
        }
        return light;
    }
}
