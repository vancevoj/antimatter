package ee.vance.antimatter.mixin.relay;

import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.modern.Relay;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Everything is noted down and in order: the other cores may begin to write the models, and are done when the game sends them. */
@Mixin(FeatureRenderDispatcher.class)
abstract class PrepareRelayMixin {
    @Inject(method = "prepareFrameWithContext", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", ordinal = 0))
    private void antimatter$begin(FeatureFrameContext context, SubmitNodeStorage nodes, CallbackInfoReturnable<FeatureRenderDispatcher.PreparedFrame> ci, @Local FeatureRenderDispatcher.PreparedFrame frame) {
        Relay.begin(frame.allSubmits);
    }

    @Inject(method = "prepareFrameWithContext", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", ordinal = 2))
    private void antimatter$end(FeatureFrameContext context, SubmitNodeStorage nodes, CallbackInfoReturnable<FeatureRenderDispatcher.PreparedFrame> ci) {
        Relay.end();
    }
}
