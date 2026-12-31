package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.Deferred;
import ee.vance.antimatter.boot.FinishingLoadScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.TransferState;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Joining a server while the background load runs: with the join overlap the connection and login go ahead and the
 * client is held before configuration (JoinGate); otherwise it waits for the load behind a short screen.
 */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenMixin {
    @Inject(method = "startConnecting", at = @At("HEAD"), cancellable = true)
    private static void antimatter$gate(Screen parent, Minecraft mc, ServerAddress address, ServerData data, boolean quickPlay, TransferState transfer, CallbackInfo ci) {
        if (Deferred.pending()) {
            if (ee.vance.antimatter.boot.JoinGate.connectServerEarly()) {
                ee.vance.antimatter.boot.JoinGate.joinStarted("server " + address);
                return;
            }
            ci.cancel();
            mc.setScreen(new FinishingLoadScreen(parent, () -> ConnectScreen.startConnecting(parent, mc, address, data, quickPlay, transfer)));
        }
    }
}
