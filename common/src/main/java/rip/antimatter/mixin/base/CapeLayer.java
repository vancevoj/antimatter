package rip.antimatter.mixin.base;

import rip.antimatter.capes.CapeHooks;
import rip.antimatter.core.Feature;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(RenderPlayer.class)
abstract class CapeLayer {
    @Shadow private net.minecraft.client.model.ModelBiped modelBipedMain;

    @Redirect(method = "renderEquippedItems(Lnet/minecraft/client/entity/AbstractClientPlayer;F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/AbstractClientPlayer;hasCape()Z"))
    private boolean am$cloth(AbstractClientPlayer player, AbstractClientPlayer subject, float partial) {
        if (player.isInvisible() || player.getHideCape()) return false;
        ResourceLocation cape = player.getLocationCape();
        if (cape == null) return false;
        return !Feature.CAPE_PHYSICS.on() || !CapeHooks.draw(player, modelBipedMain, partial, cape);
    }
}
