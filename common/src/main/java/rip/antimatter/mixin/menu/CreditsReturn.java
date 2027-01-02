package rip.antimatter.mixin.menu;

import rip.antimatter.early.MenuRoutes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiWinGame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Credits opened from the menu have no player to respawn. */
@Mixin(GuiWinGame.class)
abstract class CreditsReturn {
    @Inject(method = "sendRespawnPacket", at = @At("HEAD"), cancellable = true)
    private void am$return(CallbackInfo ci) {
        if ((Object) this instanceof MenuRoutes.Credits) {
            ci.cancel();
            Minecraft.getMinecraft().displayGuiScreen(((MenuRoutes.Credits) (Object) this).parent);
        }
    }
}
