package ee.vance.antimatter.modern;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.sim.ForeignMixins;
import io.netty.channel.Channel;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;

import java.util.ArrayList;
import java.util.Set;

/**
 * What the game thread sends to the server during one client tick goes to the network thread in one piece at the end of
 * the tick. The game hands over every packet by itself and wakes the sleeping network thread each time, which costs
 * far more than the packet. Same packets, same order, one flush.
 */
public final class TickPackets {
    private static final ArrayList<Packet<?>> WAITING = new ArrayList<>();
    private static Connection open;
    private static Thread thread;
    private static boolean flush;
    private static int state;

    private TickPackets() {
    }

    public static void begin(Minecraft mc) {
        if (!Feature.CLIENT_PACKETS.on() || open != null || (state == 0 ? check() : state) < 0) return;
        var listener = mc.getConnection();
        if (listener == null || !listener.getConnection().isConnected()) return;
        thread = Thread.currentThread();
        open = listener.getConnection();
    }

    public static void end() {
        Connection c = open;
        if (c == null) return;
        hand(c);
        open = null;
    }

    /** A mod that watches packets where the game hands them over wants to see each of them there. */
    private static int check() {
        String who = ForeignMixins.touching("net.minecraft.network.Connection", Set.of("sendPacket", "doSendPacket", "flush", "tick"));
        if (who != null) Log.info("tick.packets: off, another mod adds to the connection (" + who + ")");
        return state = who == null ? 1 : -1;
    }

    private static boolean ours(Connection c) {
        return c == open && Thread.currentThread() == thread;
    }

    /** True: the packet waits for the end of the tick. */
    public static boolean take(Connection c, Packet<?> packet, boolean flushed) {
        if (!ours(c)) return false;
        WAITING.add(packet);
        flush |= flushed;
        return true;
    }

    public static boolean takeFlush(Connection c) {
        if (!ours(c)) return false;
        flush = true;
        return true;
    }

    /** Something that must come after all packets so far: they go now. */
    public static void before(Connection c) {
        if (ours(c)) hand(c);
    }

    private static void hand(Connection c) {
        boolean f = flush;
        flush = false;
        if (WAITING.isEmpty() && !f) return;
        Packet<?>[] all = WAITING.toArray(new Packet<?>[0]);
        WAITING.clear();
        Channel channel = c.channel;
        if (channel == null) return;
        channel.eventLoop().execute(() -> {
            for (Packet<?> p : all) channel.write(p, channel.voidPromise());
            if (f) channel.flush();
        });
    }
}
