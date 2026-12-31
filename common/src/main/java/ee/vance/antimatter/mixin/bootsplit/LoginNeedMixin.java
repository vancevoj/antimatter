package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.FirstLoad;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The client's world is made here: everything has to be loaded now. Until then the server started and the loading went on side by side. */
@Mixin(ClientPacketListener.class)
abstract class LoginNeedMixin {
    @Inject(method = "handleLogin", at = @At(value = "NEW", target = "net/minecraft/client/multiplayer/MultiPlayerGameMode"))
    private void antimatter$need(ClientboundLoginPacket packet, CallbackInfo ci) {
        FirstLoad.need();
    }
}
