package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.join.JoinProbe;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Join probe: render thread time in light updates and section scheduling and uploads during a level timeline. */
@Mixin(LevelRenderer.class)
public abstract class JoinLevelCostProbeMixin {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;pollLightUpdates()V"), require = 0)
    private void antimatter$lightBegin(CallbackInfo ci) {
        JoinProbe.costBegin();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;x()D", ordinal = 0), require = 0)
    private void antimatter$lightEnd(CallbackInfo ci) {
        JoinProbe.costEnd(1);
    }

    @Inject(method = "compileSections", at = @At("HEAD"), require = 0)
    private void antimatter$compileBegin(CallbackInfo ci) {
        JoinProbe.costBegin();
    }

    @Inject(method = "compileSections", at = @At("RETURN"), require = 0)
    private void antimatter$compileEnd(CallbackInfo ci) {
        JoinProbe.costEnd(2);
    }

    @Inject(method = "renderLevel", at = @At("HEAD"), require = 0)
    private void antimatter$levelBegin(CallbackInfo ci) {
        JoinProbe.levelBegin();
    }

    @Inject(method = "renderLevel", at = @At("RETURN"), require = 0)
    private void antimatter$levelEnd(CallbackInfo ci) {
        JoinProbe.levelEnd();
    }
}
