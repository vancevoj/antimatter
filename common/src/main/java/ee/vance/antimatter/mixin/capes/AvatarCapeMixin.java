package ee.vance.antimatter.mixin.capes;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.capes.PlayerCapes;
import ee.vance.antimatter.core.Config;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Antimatter capes: the cape in a player's skin, never the wings. */
@Mixin(AvatarRenderer.class)
abstract class AvatarCapeMixin {
    @ModifyExpressionValue(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/ClientAvatarEntity;getSkin()Lnet/minecraft/world/entity/player/PlayerSkin;"))
    private PlayerSkin antimatter$cape(PlayerSkin original, @Local(argsOnly = true) Avatar avatar) {
        if (!Config.showCapes || !(avatar instanceof Player) || avatar.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) return original;
        return PlayerCapes.skin(avatar.getUUID(), original);
    }
}
