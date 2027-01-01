package ee.vance.antimatter.mixin.bootjoin;

import ee.vance.antimatter.boot.JoinGate;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayDeque;

/** Client connections keep the packets from the join's hold point on until everything is loaded (see JoinGate). */
@Mixin(Connection.class)
public abstract class ConnectionHoldMixin implements JoinGate.Holder {
    @Shadow
    @Final
    private PacketFlow receiving;

    @Shadow
    private Channel channel;

    @Shadow
    protected abstract void channelRead0(ChannelHandlerContext context, Packet<?> packet);

    @Unique
    private ArrayDeque<Packet<?>> antimatter$heldPackets;

    @Unique
    private boolean antimatter$isReleased;

    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$hold(ChannelHandlerContext context, Packet<?> packet, CallbackInfo ci) {
        if (this.receiving != PacketFlow.CLIENTBOUND || (this.antimatter$heldPackets == null && this.antimatter$isReleased)) {
            return;
        }
        try {
            if (JoinGate.intercept((Connection) (Object) this, this, packet)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_JOIN, t);
            // Hand on whatever was kept, in order, then this packet: the vanilla path from here on.
            ArrayDeque<Packet<?>> q = this.antimatter$heldPackets;
            antimatter$release();
            if (q != null) {
                q.remove(packet);
                for (Packet<?> p : q) {
                    this.channelRead0(context, p);
                }
            }
        }
    }

    @Override
    public ArrayDeque<Packet<?>> antimatter$held() {
        return this.antimatter$heldPackets;
    }

    @Override
    public void antimatter$hold(ArrayDeque<Packet<?>> q) {
        this.antimatter$heldPackets = q;
    }

    @Override
    public boolean antimatter$released() {
        return this.antimatter$isReleased;
    }

    @Override
    public void antimatter$release() {
        this.antimatter$isReleased = true;
        this.antimatter$heldPackets = null;
    }

    @Override
    public void antimatter$deliver(Packet<?> p) {
        this.channelRead0(null, p);
    }

    @Override
    public Channel antimatter$channel() {
        return this.channel;
    }
}
