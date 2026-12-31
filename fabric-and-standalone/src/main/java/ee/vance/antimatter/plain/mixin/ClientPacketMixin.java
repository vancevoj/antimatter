package ee.vance.antimatter.plain.mixin;

import ee.vance.antimatter.plain.PlainHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class ClientPacketMixin {
    @Inject(method = "handleLogin", at = @At("RETURN"))
    private void antimatter$join(ClientboundLoginPacket p, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        PlainHooks.post(new ClientPlayerNetworkEvent.LoggingIn(mc.gameMode, mc.player, mc.player.connection.getConnection()));
    }

    @Inject(method = "sendCommand", at = @At("HEAD"), cancellable = true)
    private void antimatter$command(String line, CallbackInfo ci) { if (PlainHooks.command(line)) ci.cancel(); }

    @Inject(method = "sendUnsignedCommand", at = @At("HEAD"), cancellable = true)
    private void antimatter$unsigned(String line, CallbackInfoReturnable<Boolean> ci) { if (PlainHooks.command(line)) ci.setReturnValue(true); }
}
