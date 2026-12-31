package ee.vance.antimatter.mixin.clienttick;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.modern.TickPackets;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Packets of the client tick wait for its end; whatever must come after them sends them first. */
@Mixin(Connection.class)
abstract class ConnectionTickMixin {
    @Shadow private int sentPackets;

    @Inject(method = "sendPacket", at = @At("HEAD"), cancellable = true)
    private void antimatter$wait(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        Connection self = (Connection) (Object) this;
        if (listener != null) TickPackets.before(self);
        else if (TickPackets.take(self, packet, flush)) {
            sentPackets++;
            ci.cancel();
        }
    }

    @Inject(method = "flush", at = @At("HEAD"), cancellable = true)
    private void antimatter$flushLater(CallbackInfo ci) {
        if (TickPackets.takeFlush((Connection) (Object) this)) ci.cancel();
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lio/netty/channel/Channel;flush()Lio/netty/channel/Channel;"))
    private Channel antimatter$tickFlush(Channel channel, Operation<Channel> original) {
        return TickPackets.takeFlush((Connection) (Object) this) ? channel : original.call(channel);
    }

    @Inject(method = {"disconnect(Lnet/minecraft/network/DisconnectionDetails;)V", "disconnectNonBlocking", "setupInboundProtocol", "setupOutboundProtocol"}, at = @At("HEAD"))
    private void antimatter$first(CallbackInfo ci) {
        TickPackets.before((Connection) (Object) this);
    }
}
