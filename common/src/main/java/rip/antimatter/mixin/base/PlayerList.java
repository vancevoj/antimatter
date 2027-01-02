package rip.antimatter.mixin.base;

import rip.antimatter.capes.TabStars;
import net.minecraft.client.gui.GuiPlayerTabOverlay;
import net.minecraft.client.network.NetworkPlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GuiPlayerTabOverlay.class)
abstract class PlayerList {
    @Inject(method = "getPlayerName", at = @At("RETURN"), cancellable = true)
    private void am$star(NetworkPlayerInfo player, CallbackInfoReturnable<String> name) {
        String changed = TabStars.name(player, name.getReturnValue());
        if (changed != name.getReturnValue()) name.setReturnValue(changed);
    }
}
