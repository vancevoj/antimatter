package ee.vance.antimatter.mixin.bootprobe;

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

/** World timeline for server joins (server list, direct connect, quick play, Realms). */
@Mixin(ConnectScreen.class)
public abstract class ConnectProbeMixin {
    @Inject(method = "startConnecting", at = @At("HEAD"), require = 0)
    private static void antimatter$begin(Screen parent, Minecraft mc, ServerAddress address, ServerData data, boolean quickPlay, TransferState transfer, CallbackInfo ci) {
        if (!(mc.screen instanceof ConnectScreen)) {
            ee.vance.antimatter.join.JoinProbe.beginLevel("join server " + address);
        }
    }
}
