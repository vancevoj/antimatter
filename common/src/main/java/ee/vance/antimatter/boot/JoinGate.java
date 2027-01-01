package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** This protocol enters play immediately after login. Hold the first world packet and everything behind it. */
public final class JoinGate {
    public enum Point { NONE, LOGIN }

    /** Implemented by Connection (mixin): its held packets and the way to hand them on. */
    public interface Holder {
        ArrayDeque<Packet<?>> antimatter$held();

        void antimatter$hold(ArrayDeque<Packet<?>> q);

        boolean antimatter$released();

        void antimatter$release();

        /** Runs the vanilla packet handling for a packet kept earlier (network thread). */
        void antimatter$deliver(Packet<?> p);

        io.netty.channel.Channel antimatter$channel();
    }

    private static volatile Point local;
    private static String localWhy = "";
    private static volatile Point remote;
    private static String remoteWhy = "";
    private static volatile boolean joining;
    private static final Set<Holder> HELD = ConcurrentHashMap.newKeySet();
    private static int overlapped;
    private static volatile int heldPackets;
    private static volatile double holdStart = -1;
    private static volatile double holdEnd = -1;
    private static volatile String lastPoint = "";
    private static String lastJoin = "";

    private JoinGate() {
    }

    public static boolean on() {
        return Feature.BOOT_JOIN.on();
    }

    /** A world or server join that started while the background load runs, and the load is not done yet. */
    public static boolean joining() {
        return joining && Deferred.pending();
    }

    // ---------------------------------------------------------------- decisions (game thread)

    /** Singleplayer: may the client connect to its server before everything is loaded? */
    public static boolean connectEarly() {
        return on() && pointFor(true) != Point.NONE;
    }

    /** Server list, direct connect, Realms: may the connection start before everything is loaded? */
    public static boolean connectServerEarly() {
        return on() && pointFor(false) != Point.NONE;
    }

    /** A join starts while the background load runs (world open, create, server connect). */
    public static void joinStarted(String what) {
        if (!Deferred.pending() || !on()) {
            return;
        }
        if (!joining) {
            overlapped++;
            heldPackets = 0;
            holdStart = -1;
            holdEnd = -1;
            lastPoint = "";
        }
        joining = true;
        lastJoin = what;
        Deferred.needed("join: " + what);
    }

    /** A new two-phase load starts: its background part may have other listeners, so the proof is made again. */
    static void newSplit() {
        if (HELD.isEmpty()) {
            synchronized (JoinGate.class) {
                local = null;
                remote = null;
            }
        }
    }

    static Point pointFor(boolean memory) {
        try {
            if (memory) {
                if (local == null) {
                    decide();
                }
                return local;
            }
            if (remote == null) {
                decide();
            }
            return remote;
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_JOIN, t);
            return Point.NONE;
        }
    }

    private static synchronized void decide() {
        String other = ee.vance.antimatter.core.ForeignPatches.on(Connection.class.getName(),
                net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl.class.getName(),
                net.minecraft.client.multiplayer.ClientPacketListener.class.getName());
        boolean safe = other == null && Deferred.lateMods().isEmpty();
        localWhy = remoteWhy = safe ? "login starts play" : "a mod may use late resources";
        local = remote = safe ? Point.LOGIN : Point.NONE;
    }

    public static boolean intercept(Connection c, Holder h, Packet<?> p) {
        ArrayDeque<Packet<?>> q = h.antimatter$held();
        if (q != null) {
            if (p instanceof ClientboundKeepAlivePacket || p instanceof ClientboundDisconnectPacket) {
                return false; // vanilla handles these on this thread as they arrive
            }
            q.add(p);
            heldPackets++;
            return true;
        }
        if (h.antimatter$released() || !Deferred.pending() || !on()) {
            return false;
        }
        Point point = c.isMemoryConnection() ? local : remote;
        if (point == null || point == Point.NONE) {
            return false;
        }
        boolean start = p instanceof ClientboundLoginPacket;
        if (!start) {
            return false;
        }
        q = new ArrayDeque<>();
        q.add(p);
        h.antimatter$hold(q);
        heldPackets++;
        holdStart = BootClock.now();
        lastPoint = point.name();
        HELD.add(h);
        BootClock.world("join.hold." + point.name().toLowerCase());
        Log.info("Join overlap: holding the client at " + point + " until everything is loaded");
        if (!Deferred.pending()) {
            // The background load ended while this packet was on its way in: hand everything on at once.
            HELD.remove(h);
            drain(h);
        }
        return true;
    }

    private static void drain(Holder h) {
        ArrayDeque<Packet<?>> q = h.antimatter$held();
        h.antimatter$release();
        if (q == null) {
            return;
        }
        holdEnd = BootClock.now();
        BootClock.world("join.release");
        for (Packet<?> p : q) {
            if (!h.antimatter$channel().isOpen()) {
                break;
            }
            h.antimatter$deliver(p);
        }
    }

    // ---------------------------------------------------------------- release (game thread)

    /** Everything is loaded: every held connection gets its packets, in order, on its own network thread. */
    public static void loaded() {
        joining = false;
        List<Holder> list = new ArrayList<>(HELD);
        HELD.clear();
        for (Holder h : list) {
            try {
                h.antimatter$channel().eventLoop().execute(() -> {
                    try {
                        drain(h);
                    } catch (Throwable t) {
                        Log.error("Join overlap: handing on held packets failed", t);
                        h.antimatter$channel().close();
                    }
                });
            } catch (Throwable t) {
                Log.error("Join overlap: handing on held packets failed", t);
            }
        }
    }

    /** Back on the menus without a world (cancelled or failed join). */
    public static void menu() {
        if (joining && Minecraft.getInstance().getConnection() == null && Minecraft.getInstance().getSingleplayerServer() == null) {
            joining = false;
        }
    }

    // ---------------------------------------------------------------- report

    public static List<String> report() {
        List<String> out = new ArrayList<>();
        if (!on() && local == null) {
            out.add("Join overlap: off" + (Guard.failed(Feature.BOOT_JOIN) ? " (failed this session)" : ""));
            return out;
        }
        if (local == null && remote == null) {
            out.add("Join overlap: no join during the background load this session");
            return out;
        }
        out.add("Join overlap: singleplayer holds at " + local + " (" + localWhy + "), servers at " + remote);
        if (holdStart >= 0) {
            out.add(String.format("  last (%s): client held at %s for %.2f s, %d packets kept in order", lastJoin, lastPoint,
                    (holdEnd >= 0 ? holdEnd : BootClock.now()) - holdStart, heldPackets));
        }
        out.add("  joins started while loading: " + overlapped);
        return out;
    }

    /** Lab: the hold point is forced with -Dantimatter.boot.joinHold=NONE|CONFIG|FINISH|LOGIN (both connection kinds). */
    static {
        String forced = System.getProperty("antimatter.boot.joinHold");
        if (forced != null) {
            try {
                Point p = Point.valueOf(forced.toUpperCase());
                local = p;
                remote = p;
                localWhy = "forced by the lab";
                remoteWhy = "forced by the lab";
            } catch (IllegalArgumentException ignored) {
            }
        }
    }
}
