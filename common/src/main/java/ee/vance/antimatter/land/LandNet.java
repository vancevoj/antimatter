package ee.vance.antimatter.land;

import java.nio.charset.StandardCharsets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * The packets of the land on Minecraft 26.4.1. They go past the lists of known packets that mod loaders keep, so the same code serves
 * all of them (mixin.distantland.LandPayloadMixin).
 */
public final class LandNet {
    private static final Identifier LAND = Identifier.parse(LandServer.CHANNEL), REGISTER = Identifier.withDefaultNamespace("register");
    private static final int LARGEST = 1 << 20;

    /** Bytes under a name. */
    public record Payload(Identifier id, byte[] bytes) implements CustomPacketPayload {
        @Override
        public Type<Payload> type() {
            return new Type<>(id);
        }
    }

    private LandNet() {
    }

    /** The game's thread. */
    static void send(byte[] payload) {
        ClientPacketListener to = Minecraft.getInstance().getConnection();
        if (to == null) return;
        // The channel's name comes first: a server sends nothing on channels a client has not named.
        to.getConnection().send(new ServerboundCustomPayloadPacket(new Payload(REGISTER, LandServer.CHANNEL.getBytes(StandardCharsets.US_ASCII))));
        to.getConnection().send(new ServerboundCustomPayloadPacket(new Payload(LAND, payload)));
    }

    /** A payload is written: true when it was one of ours. */
    public static boolean write(FriendlyByteBuf to, CustomPacketPayload payload) {
        if (!(payload instanceof Payload p)) return false;
        to.writeIdentifier(p.id);
        to.writeBytes(p.bytes);
        return true;
    }

    /** A payload is read: ours, or null and nothing was taken from the packet. */
    public static CustomPacketPayload read(FriendlyByteBuf from) {
        int start = from.readerIndex();
        Payload mine = null;
        try {
            Identifier id = from.readIdentifier();
            boolean land = id.equals(LAND);
            if ((land || id.equals(REGISTER)) && from.readableBytes() <= LARGEST) {
                byte[] b = new byte[from.readableBytes()];
                from.getBytes(from.readerIndex(), b);
                if (land) mine = new Payload(id, b);
                else LandServer.offered(b);
            }
        } catch (RuntimeException e) {
            // Whoever reads it next says what is wrong with it.
        }
        if (mine == null) from.readerIndex(start);
        else from.skipBytes(from.readableBytes());
        return mine;
    }
}
