package ee.vance.antimatter.mixin.distantland;

import ee.vance.antimatter.land.LandNet;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The one place every custom packet goes through, with any mod loader and without one. */
@Mixin(targets = "net.minecraft.network.protocol.common.custom.CustomPacketPayload$1")
abstract class LandPayloadMixin {
    @Inject(method = "encode(Lnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$write(FriendlyByteBuf to, CustomPacketPayload payload, CallbackInfo ci) {
        if (LandNet.write(to, payload)) ci.cancel();
    }

    @Inject(method = "decode(Lnet/minecraft/network/FriendlyByteBuf;)Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;", at = @At("HEAD"), cancellable = true)
    private void antimatter$read(FriendlyByteBuf from, CallbackInfoReturnable<CustomPacketPayload> cir) {
        CustomPacketPayload mine = LandNet.read(from);
        if (mine != null) cir.setReturnValue(mine);
    }
}
