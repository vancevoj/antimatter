package rip.antimatter.mixin.base;

import rip.antimatter.visual.Effects;
import net.minecraft.client.renderer.entity.layers.LayerArmorBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LayerArmorBase.class)
abstract class ArmorGlint {
    @Inject(method = "renderGlint", at = @At("HEAD"), cancellable = true)
    private void am$skip(CallbackInfo ci) { if (Effects.strength() == 0) ci.cancel(); }

    @ModifyConstant(method = "renderGlint", constant = {
            @Constant(floatValue = .76f)})
    private float am$color(float color) { return color * Effects.strength(); }

    @ModifyArg(method = "renderGlint", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;translate(FFF)V"), index = 1)
    private float am$time(float value) { return value * Effects.speed(); }
}
