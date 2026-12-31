package ee.vance.antimatter.mixin.tabstar;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.capes.TabStars;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PlayerTabOverlay.class)
abstract class TabStarMixin {
    @ModifyReturnValue(method = "getNameForDisplay", at = @At("RETURN"))
    private Component antimatter$star(Component name, PlayerInfo player) {
        return TabStars.name(player, name);
    }
}
