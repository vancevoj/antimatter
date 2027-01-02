package rip.antimatter.mixin.base;

import rip.antimatter.scale.RenderScale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.shader.Framebuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class WorldTarget {
    @Inject(method = "getFramebuffer", at = @At("HEAD"), cancellable = true)
    private void am$target(CallbackInfoReturnable<Framebuffer> ci) {
        Framebuffer target = RenderScale.target();
        if (target != null) ci.setReturnValue(target);
    }
}
