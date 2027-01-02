package rip.antimatter.mixin.base;

import rip.antimatter.visual.Effects;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(net.minecraft.client.renderer.entity.RenderItem.class)
abstract class ItemGlint {
    @ModifyConstant(method = {"renderDroppedItem(Lnet/minecraft/entity/item/EntityItem;Lnet/minecraft/util/IIcon;IFFFF)V", "renderDroppedItem(Lnet/minecraft/entity/item/EntityItem;Lnet/minecraft/util/IIcon;IFFFFI)V"}, constant = @Constant(floatValue = .76f))
    private float am$color(float value) { return value * Effects.strength(); }

    @Redirect(method = {"renderItemAndEffectIntoGUI", "renderEffect"}, require = 0, at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/opengl/GL11;glColor4f(FFFF)V", remap = false))
    private void am$glint(float r, float g, float b, float a) {
        float factor = (r == .5f && g == .25f && b == .8f) ? Effects.strength() : 1f;
        rip.antimatter.gl.Graphics.color(r * factor, g * factor, b * factor, a);
    }

    @Redirect(method = {"renderDroppedItem(Lnet/minecraft/entity/item/EntityItem;Lnet/minecraft/util/IIcon;IFFFF)V", "renderDroppedItem(Lnet/minecraft/entity/item/EntityItem;Lnet/minecraft/util/IIcon;IFFFFI)V", "renderGlint"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;getSystemTime()J"))
    private long am$time() { return (long) (Minecraft.getSystemTime() * (double) Effects.speed()); }
}
