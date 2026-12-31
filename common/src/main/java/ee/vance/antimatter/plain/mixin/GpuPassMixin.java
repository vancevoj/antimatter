package ee.vance.antimatter.plain.mixin;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import ee.vance.antimatter.modern.GpuPasses;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Time marks around every pass, only while GpuPasses measures. */
@Mixin(FrontendCommandEncoder.class)
abstract class GpuPassMixin {
    @Inject(method = "createRenderPass(Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor;)Lcom/mojang/renderpearl/api/commands/RenderPass;", at = @At("HEAD"))
    private void antimatter$begin(RenderPassDescriptor d, CallbackInfoReturnable<RenderPass> ci) {
        if (GpuPasses.on) GpuPasses.begin((CommandEncoder) this, d.label().get());
    }

    @Inject(method = "submitRenderPass", at = @At("RETURN"))
    private void antimatter$end(CallbackInfo ci) {
        if (GpuPasses.on) GpuPasses.end((CommandEncoder) this);
    }

    @Inject(method = "submit", at = @At("RETURN"))
    private void antimatter$frame(CallbackInfo ci) {
        if (GpuPasses.on) GpuPasses.frame();
    }
}
