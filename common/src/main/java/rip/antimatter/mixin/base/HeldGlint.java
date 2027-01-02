package rip.antimatter.mixin.base;

import rip.antimatter.visual.Effects;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(net.minecraft.client.renderer.ItemRenderer.class)
abstract class HeldGlint {
    @ModifyConstant(method = {"renderItem(Lnet/minecraft/entity/EntityLivingBase;Lnet/minecraft/item/ItemStack;I)V", "renderItem(Lnet/minecraft/entity/EntityLivingBase;Lnet/minecraft/item/ItemStack;ILnet/minecraftforge/client/IItemRenderer$ItemRenderType;)V"}, constant = @Constant(floatValue = .76f))
    private float am$color(float value) { return value * Effects.strength(); }

    @Redirect(method = {"renderItem(Lnet/minecraft/entity/EntityLivingBase;Lnet/minecraft/item/ItemStack;I)V", "renderItem(Lnet/minecraft/entity/EntityLivingBase;Lnet/minecraft/item/ItemStack;ILnet/minecraftforge/client/IItemRenderer$ItemRenderType;)V"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;getSystemTime()J"))
    private long am$time() { return (long) (Minecraft.getSystemTime() * (double) Effects.speed()); }
}
