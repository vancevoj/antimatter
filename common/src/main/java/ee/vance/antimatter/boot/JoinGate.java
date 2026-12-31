package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.configuration.ClientboundFinishConfigurationPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Overlapped join: a world or a server opened while the background part of the first load runs goes ahead at once.
 * The integrated server starts, the client connects, logs in and runs the configuration phase (registry and tag sync)
 * while the background load finishes. Only the client's own world starts after it: the packets from the hold point on
 * are kept, in order, on the network thread, and handed to the game exactly as they arrived once everything is loaded.
 * So every client event of the join (level load, login, entities, chunks, recipes, screens) still comes after every
 * resource reload listener applied, as in vanilla.
 *
 * <p>Hold points, latest first, each used only when the code that runs before it is proven not to touch what the
 * background load builds ({@link CodeScan}):
 * <ul>
 *   <li>LOGIN: the world's first packet. Before it the client finishes configuration: registries and tags are built,
 *       {@code TagsUpdatedEvent} and {@code RegisterBrewingRecipesEvent} fire, the server places the player and loads
 *       the chunks around it. Singleplayer only.</li>
 *   <li>FINISH: the end of configuration. Before it: login and every configuration payload (mods' configuration
 *       handlers). Singleplayer only.</li>
 *   <li>CONFIG: the first configuration packet. Before it: the connection and login. Servers always stop here: their
 *       configuration can sync registries and configs into global state that the background load reads.</li>
 *   <li>NONE: the old gate (the connection starts when everything is loaded).</li>
 * </ul>
 * Keep-alive and disconnect packets are handled at once, as vanilla does on the network thread.
 */
public final class JoinGate {
    public enum Point { NONE, CONFIG, FINISH, LOGIN }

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
        synchronized (JoinGate.class) {
            local = null;
            remote = null;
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
        if (local != null && remote != null) {
            return;
        }
        long t0 = System.nanoTime();
        Set<String> lateMods = Deferred.lateMods();
        ClassLoader cl = JoinGate.class.getClassLoader();
        // Login phase: the client's handshake listener (mods' mixins into it).
        String login = mixins(lateMods, cl, "net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl", null);
        // Configuration phase up to its end: the configuration listeners and every client configuration payload handler.
        String config = login;
        if (config == null) {
            config = mixins(lateMods, cl, "net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl", null);
        }
        if (config == null) {
            config = mixins(lateMods, cl, "net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl", null);
        }
        if (config == null) {
            config = payloadHandlers(lateMods, cl);
        }
        // The end of configuration: registries and tags built, TagsUpdatedEvent, the play listener constructed
        // (RegisterBrewingRecipesEvent fires in its constructor).
        String finish = config;
        if (finish == null) {
            finish = listeners(lateMods, cl, net.neoforged.neoforge.event.TagsUpdatedEvent.class);
        }
        if (finish == null) {
            finish = listeners(lateMods, cl, net.neoforged.neoforge.event.brewing.RegisterBrewingRecipesEvent.class);
        }
        for (String[] t : new String[][]{
                {"net.minecraft.client.multiplayer.TagCollector", null},
                {"net.minecraft.client.multiplayer.RegistryDataCollector", null},
                {"net.minecraft.client.multiplayer.ClientPacketListener", "<init>"},
                {"net.minecraft.client.multiplayer.ClientAdvancements", "<init>"},
                {"net.minecraft.client.multiplayer.ClientSuggestionProvider", "<init>"},
                {"net.minecraft.world.item.crafting.RecipeManager", "<init>"},
                {"net.minecraft.world.item.alchemy.PotionBrewing", "bootstrap"}}) {
            if (finish != null) {
                break;
            }
            finish = mixins(lateMods, cl, t[0], t[1]);
        }
        if (local == null) {
            if (login != null) {
                local = Point.NONE;
                localWhy = login;
            } else if (config != null) {
                local = Point.CONFIG;
                localWhy = config;
            } else if (finish != null) {
                local = Point.FINISH;
                localWhy = finish;
            } else {
                local = Point.LOGIN;
                localWhy = "every listener before the world's first packet proven";
            }
        }
        if (remote == null) {
            remote = login != null ? Point.NONE : Point.CONFIG;
            remoteWhy = login != null ? login : "servers: configuration can sync registries and configs";
        }
        Log.info(String.format("Join overlap: singleplayer holds at %s (%s), servers at %s (%s); proof took %.0f ms",
                local, localWhy, remote, remoteWhy, (System.nanoTime() - t0) / 1e6));
    }

    /** Foreign mixins into a vanilla class, only their handlers for {@code method} when given. */
    private static String mixins(Set<String> lateMods, ClassLoader cl, String target, String method) {
        for (IMixinInfo m : MixinScan.mixinsOf(target)) {
            String cls = m.getClassName();
            if (cls.startsWith("ee.vance.antimatter.")) {
                continue;
            }
            ClassNode cn = read(cl, cls.replace('.', '/'));
            String why = "mixin " + cls + " (" + m.getConfig().getName() + ") into " + target.substring(target.lastIndexOf('.') + 1);
            if (cn == null) {
                return why + " could not be read";
            }
            List<MethodNode> roots = new ArrayList<>();
            for (MethodNode mn : cn.methods) {
                if (method == null || targets(mn, method)) {
                    roots.add(mn);
                }
            }
            if (roots.isEmpty()) {
                continue;
            }
            String hit = scanner(lateMods, cl).scanMethods(cn, roots, why);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    /** True when an injector annotation on this handler names the method (Mixin's "method" attribute). */
    private static boolean targets(MethodNode mn, String method) {
        List<AnnotationNode> all = new ArrayList<>();
        if (mn.visibleAnnotations != null) {
            all.addAll(mn.visibleAnnotations);
        }
        if (mn.invisibleAnnotations != null) {
            all.addAll(mn.invisibleAnnotations);
        }
        for (AnnotationNode a : all) {
            if (a.values == null) {
                continue;
            }
            for (int i = 0; i + 1 < a.values.size(); i += 2) {
                if ("method".equals(a.values.get(i)) && a.values.get(i + 1) instanceof List<?> l) {
                    for (Object o : l) {
                        String s = String.valueOf(o);
                        if (s.equals(method) || s.startsWith(method + "(") || s.startsWith(method + "*") || s.contains(";" + method + "(")) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /** Every listener for this event on the game bus. */
    private static String listeners(Set<String> lateMods, ClassLoader cl, Class<?> event) {
        List<Object> found = BusListeners.of(event);
        if (found == null) {
            return "listeners of " + event.getSimpleName() + " could not be listed";
        }
        for (Object l : found) {
            String hit = scanListener(lateMods, cl, l, event.getSimpleName());
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    private static String scanListener(Set<String> lateMods, ClassLoader cl, Object listener, String what) {
        return scanTarget(lateMods, cl, BusListeners.target(listener), listener, what + " listener");
    }

    static String scanTarget(Set<String> lateMods, ClassLoader cl, BusListeners.Target t, Object o, String what) {
        if (t == null) {
            return "a " + what + " (" + o + ") could not be resolved";
        }
        String why = what + " " + t.describe();
        CodeScan s = scanner(lateMods, cl);
        if (t.method() != null) {
            return s.scanMethod(t.internalName(), t.method(), null, why);
        }
        // A lambda: the class that made it, every lambda of the listener's interface type in it.
        String sam = o instanceof net.neoforged.neoforge.network.handling.IPayloadHandler<?>
                ? "net/neoforged/neoforge/network/handling/IPayloadHandler" : "java/util/function/Consumer";
        return s.scanLambdas(t.internalName(), sam, why);
    }

    /** Client handlers of every configuration payload (NeoForge's registry of payload handlers). */
    @SuppressWarnings("unchecked")
    private static String payloadHandlers(Set<String> lateMods, ClassLoader cl) {
        try {
            Class<?> reg = Class.forName("net.neoforged.neoforge.network.registration.NetworkRegistry");
            java.lang.reflect.Field f = reg.getDeclaredField("PAYLOAD_REGISTRATIONS");
            f.setAccessible(true);
            Map<Object, Map<Object, Object>> all = (Map<Object, Map<Object, Object>>) f.get(null);
            Map<Object, Object> conf = all.get(net.minecraft.network.ConnectionProtocol.CONFIGURATION);
            if (conf == null) {
                return null;
            }
            for (Map.Entry<Object, Object> e : conf.entrySet()) {
                Object registration = e.getValue();
                Object handler = registration.getClass().getMethod("handler").invoke(registration);
                List<Object> leaves = new ArrayList<>();
                unwrapHandler(handler, leaves, 0);
                for (Object h : leaves) {
                    String cls = h.getClass().getName();
                    if (cls.startsWith("net.neoforged.")) {
                        continue; // NeoForge's own configuration handlers: known, they only set up the connection
                    }
                    String hit = scanTarget(lateMods, cl, BusListeners.ofObject(h, "handle"), h, "configuration payload " + e.getKey() + " handler");
                    if (hit != null) {
                        return hit;
                    }
                }
            }
            return null;
        } catch (Throwable t) {
            return "configuration payload handlers could not be listed: " + t;
        }
    }

    private static void unwrapHandler(Object h, List<Object> out, int depth) throws Exception {
        if (h == null) {
            return;
        }
        String n = h.getClass().getName();
        if (depth < 4 && n.equals("net.neoforged.neoforge.network.handling.DirectionalPayloadHandler")) {
            unwrapHandler(h.getClass().getMethod("clientSide").invoke(h), out, depth + 1);
            return;
        }
        if (depth < 4 && n.equals("net.neoforged.neoforge.network.handling.MainThreadPayloadHandler")) {
            unwrapHandler(h.getClass().getMethod("handler").invoke(h), out, depth + 1);
            return;
        }
        out.add(h);
    }

    static CodeScan scanner(Set<String> lateMods, ClassLoader cl) {
        return new CodeScan(ModOwner::ofInternal, lateMods, cl);
    }

    private static ClassNode read(ClassLoader cl, String internal) {
        try (InputStream in = cl.getResourceAsStream(internal + ".class")) {
            if (in == null) {
                return null;
            }
            ClassNode cn = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(cn, ClassReader.SKIP_FRAMES);
            return cn;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------------------------------------------------------- network thread

    /** Connection.channelRead0 head, client side: true when this packet is kept for later. */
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
        boolean start = switch (point) {
            case CONFIG -> c.getPacketListener() instanceof ClientConfigurationPacketListenerImpl && !(p instanceof ClientboundKeepAlivePacket)
                    && !(p instanceof ClientboundDisconnectPacket);
            case FINISH -> p instanceof ClientboundFinishConfigurationPacket;
            case LOGIN -> p instanceof ClientboundLoginPacket;
            default -> false;
        };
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

    static {
    }
}
