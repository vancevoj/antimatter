package ee.vance.antimatter.mixin.cleanmask;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import ee.vance.antimatter.modern.CleanMask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** gpu.cleanMask, see {@link CleanMask}: every way in which something gets into a picture, whoever draws. */
@Mixin(FrontendCommandEncoder.class)
abstract class UsedMaskMixin {
    @Inject(method = "createRenderPass(Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor;)Lcom/mojang/renderpearl/api/commands/RenderPass;", at = @At("HEAD"))
    private void antimatter$drawn(RenderPassDescriptor pass, CallbackInfoReturnable<RenderPass> cir) {
        var into = pass.attachments();
        for (int i = 0, n = into.size(); i < n; i++) CleanMask.into(into.get(i).textureView().texture());
    }

    @Inject(method = "writeToTexture", at = @At("HEAD"))
    private void antimatter$written(CallbackInfo ci, @Local(argsOnly = true) GpuTexture into) {
        CleanMask.into(into);
    }

    @Inject(method = "copyTextureToTexture", at = @At("HEAD"))
    private void antimatter$copied(CallbackInfo ci, @Local(argsOnly = true, ordinal = 1) GpuTexture into) {
        CleanMask.into(into);
    }
}
