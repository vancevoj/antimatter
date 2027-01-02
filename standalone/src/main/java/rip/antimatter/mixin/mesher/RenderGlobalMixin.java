package rip.antimatter.mixin.mesher;

import rip.antimatter.mesher.Region;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
abstract class RenderGlobalMixin {
    @Inject(method = "loadRenderers", at = @At("RETURN")) private void am$again(CallbackInfo ci) { Region.Traits.current++; }
}
