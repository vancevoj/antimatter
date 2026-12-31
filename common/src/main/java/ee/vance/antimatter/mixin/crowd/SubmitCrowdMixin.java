package ee.vance.antimatter.mixin.crowd;

import ee.vance.antimatter.modern.Crowd;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Where the game notes down its entities, the crowd's are already finished. */
@Mixin(LevelRenderer.class)
public abstract class SubmitCrowdMixin {
    @Shadow @Final private SubmitNodeStorage submitNodeStorage;

    @Inject(method = "submitFeatures", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;submitEntities(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/state/level/LevelRenderState;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V"))
    private void antimatter$finish(LevelRenderState state, SubmitNodeCollector out, boolean outline, CallbackInfo ci) {
        Crowd.finish(submitNodeStorage);
    }
}
