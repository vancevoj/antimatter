package rip.antimatter.mixin.base;

import rip.antimatter.visual.Effects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderItem.class)
abstract class ItemGlint {
    @Inject(method = "renderEffect", at = @At("HEAD"), cancellable = true)
    private void am$skip(CallbackInfo ci) { if (Effects.strength() == 0) ci.cancel(); }

    @ModifyConstant(method = "renderEffect", constant = @Constant(intValue = -8372020))
    private int am$color(int color) { return Effects.tint(color); }

    @Redirect(method = "renderEffect", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getSystemTime()J"))
    private long am$time() { return (long) (Minecraft.getSystemTime() * (double) Effects.speed()); }
}
