package rip.antimatter.mixin.base;

import rip.antimatter.capes.CapeHooks;
import rip.antimatter.core.Feature;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.layers.LayerCape;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraft.init.Items;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LayerCape.class)
abstract class CapeLayer {
    @Shadow @Final private RenderPlayer playerRenderer;

    @Inject(method = "doRenderLayer(Lnet/minecraft/client/entity/AbstractClientPlayer;FFFFFFF)V", at = @At("HEAD"), cancellable = true)
    private void am$cloth(AbstractClientPlayer player, float walk, float stride, float time, float age,
                          float yaw, float pitch, float scale, CallbackInfo ci) {
        if (!Feature.CAPE_PHYSICS.on() || !player.hasPlayerInfo() || player.isInvisible()
                || !player.isWearing(EnumPlayerModelParts.CAPE)
                || player.getItemStackFromSlot(EntityEquipmentSlot.CHEST).getItem() == Items.ELYTRA) return;
        ResourceLocation cape = player.getLocationCape();
        if (cape != null && CapeHooks.draw(player, playerRenderer.getMainModel(), time, cape)) ci.cancel();
    }
}
