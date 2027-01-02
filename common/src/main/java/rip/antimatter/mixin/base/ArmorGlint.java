package rip.antimatter.mixin.base;

import rip.antimatter.visual.Effects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(net.minecraft.client.renderer.entity.RendererLivingEntity.class)
abstract class ArmorGlint {
    @ModifyConstant(method = "doRender(Lnet/minecraft/entity/EntityLivingBase;DDDFF)V", constant = @Constant(floatValue = .76f))
    private float am$color(float value) { return value * Effects.strength(); }

    @ModifyArg(method = "doRender(Lnet/minecraft/entity/EntityLivingBase;DDDFF)V", index = 1, at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/opengl/GL11;glTranslatef(FFF)V", ordinal = 1, remap = false))
    private float am$slide(float value) { return value * Effects.speed(); }
}
