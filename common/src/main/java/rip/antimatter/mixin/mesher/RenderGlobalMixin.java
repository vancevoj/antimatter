package rip.antimatter.mixin.mesher;

import rip.antimatter.mesher.Region;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
abstract class RenderGlobalMixin {
    @ModifyArg(method = "loadRenderers", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/BlockLeaves;setGraphicsLevel(Z)V"), index = 0)
    private boolean am$leaves(boolean fancy) {
        return fancy || rip.antimatter.core.Feature.LEAF_CULL.on();
    }

    @Inject(method = "loadRenderers", at = @At("RETURN")) private void am$again(CallbackInfo ci) { Region.Traits.current++; }
}
