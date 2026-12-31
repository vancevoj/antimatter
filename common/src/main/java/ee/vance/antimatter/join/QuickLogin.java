package ee.vance.antimatter.join;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.network.TickablePacketListener;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;

import java.lang.ref.WeakReference;

/**
 * Entering a world on this machine. Between the client and the server of the same game the way in is a conversation of
 * about six questions, and the server looks at each answer only when its next tick begins, up to 50 ms later. While the
 * player is on the way in, and nobody else is in the world, the server thread looks between two ticks too. The same
 * methods answer in the same order on the same thread.
 */
public final class QuickLogin {
    /** The listener of the player who is on the way in; set on the network thread. */
    private static volatile TickablePacketListener entering;
    private static volatile boolean verify;
    /** Weak: a thread that has ended still knows its work, and that is the whole server with its worlds. */
    private static volatile WeakReference<Thread> server = new WeakReference<>(null);
    private static long next;

    private QuickLogin() {
    }

    /** The name is known; the server's next tick would let the player in. */
    public static void verify(TickablePacketListener login) {
        entering = login;
        verify = true;
        wake();
    }

    public static void configure(TickablePacketListener configuration) {
        entering = configuration;
        wake();
    }

    public static void entered() {
        entering = null;
    }

    private static void wake() {
        Thread t = server.get();
        if (t != null) java.util.concurrent.locks.LockSupport.unpark(t);
    }

    /** Server thread, waiting for its next tick. True: a player is on the way in, look again soon. */
    public static boolean step(MinecraftServer s) {
        if (!s.isSingleplayer() || !Feature.JOIN_QUICK.on()) return false;
        if (server.get() != Thread.currentThread()) server = new WeakReference<>(Thread.currentThread());
        TickablePacketListener l = entering;
        if (l == null) return false;
        if (s.getPlayerCount() != 0 || !l.isAcceptingMessages()) {
            entering = null;
            return false;
        }
        try {
            s.packetProcessor().processQueuedPackets();
            l = entering;
            if (l == null) return true;
            long now = System.nanoTime();
            if (now - next < 0) return true;
            next = now + 1_000_000;
            if (l instanceof ServerLoginPacketListenerImpl) {
                if (!verify) return true;
                verify = false;
            }
            l.tick();
            return true;
        } catch (RuntimeException e) {
            Guard.fail(Feature.JOIN_QUICK, e);
            entering = null;
            throw e;
        }
    }
}
