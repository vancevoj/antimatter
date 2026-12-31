package ee.vance.antimatter.plain.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import ee.vance.antimatter.modern.GpuPasses;
import java.util.function.Supplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Time marks at the named groups inside a pass, only while GpuPasses measures. */
@Mixin(FrontendRenderPass.class)
abstract class GpuGroupMixin {
    @Inject(method = "pushDebugGroup", at = @At("HEAD"))
    private void antimatter$group(Supplier<String> label, CallbackInfo ci) {
        if (GpuPasses.on) GpuPasses.group((RenderPass) this, label.get());
    }

    @Inject(method = "popDebugGroup", at = @At("HEAD"))
    private void antimatter$rest(CallbackInfo ci) {
        if (GpuPasses.on) GpuPasses.group((RenderPass) this, null);
    }
}
