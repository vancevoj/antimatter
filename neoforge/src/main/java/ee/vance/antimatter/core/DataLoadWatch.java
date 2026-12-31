package ee.vance.antimatter.core;

import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Self-check for every mod: one data pack load per world, and none next to a live world.
 *
 * <p>A data pack load is not a pure function. Creating its reload listeners fires {@code AddReloadListenerEvent},
 * where NeoForge replaces its static loot modifier manager and data map loader and mods replace their own managers;
 * the listeners' preparation, on worker threads, runs mods' side effects (Mantle's early listeners empty Neo Tinkers'
 * recipe caches, refilled only by the recipes the apply step makes). So the global state a world runs on belongs to
 * the newest load, whether or not its result was used. A load that starts while a world runs, or between a world's
 * own load and its start, silently swaps that state: no loot modifiers, no melting fuel, stale caches, for any mod.
 * Vanilla never does that (its loads block the screen, and a running server only reloads on its own thread).
 *
 * <p>Checked here, at no cost on any frame:
 * <ul>
 *   <li>every {@code ReloadableServerResources.loadResources} call: while a server runs, only that server's own reload
 *       may start one; on a client with no world, only the game thread (vanilla's world list, Create New World, data
 *       pack screen), never a worker (a preload whose result can be thrown away);</li>
 *   <li>server start: the world runs on the newest load's data, not on an older one with a newer load's statics.</li>
 * </ul>
 * A violation logs one error with the stack that started it. In development it throws instead.
 */
public final class DataLoadWatch {
    private static final AtomicInteger LOADS = new AtomicInteger();
    /** Recipe manager of the newest load whose listeners exist (identity of that load's ReloadableServerResources). */
    private static volatile Object newest;
    private static volatile int newestSeq;

    private DataLoadWatch() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, AddReloadListenerEvent.class, e -> {
            newest = e.getServerResources().getRecipeManager();
            newestSeq = LOADS.get();
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ServerStartedEvent.class, e -> started(e.getServer()));
    }

    /** {@code ReloadableServerResources.loadResources} starts, on its caller's thread. */
    public static void loadStarting() {
        int n = LOADS.incrementAndGet();
        if (!Feature.DATA_LOAD_CHECK.on()) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        boolean serverThread = server != null && server.isSameThread();
        String why = verdict(server != null, serverThread, clientThread());
        if (why != null && server != null && serverReloadOnStack()) {
            why = null; // MinecraftServer.reloadResources called from another thread: still the server's own reload
        }
        if (why != null) {
            violation("data pack load #" + n + " on thread '" + Thread.currentThread().getName() + "' " + why);
        }
    }

    /**
     * Why a load may not start here, or null when it may.
     * @param serverLive   a server runs in this JVM (a world is open, or its server is starting)
     * @param serverThread the load starts on that server's own thread (its /reload)
     * @param gameThread   the client's game thread
     */
    static String verdict(boolean serverLive, boolean serverThread, boolean gameThread) {
        if (serverLive) {
            return serverThread ? null : "started while a world is live, outside the server's own reload";
        }
        if (!gameThread) {
            return "started off the game thread with no world open (a preload: its result can be thrown away, its static state stays)";
        }
        return null;
    }

    private static boolean clientThread() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return mc != null && mc.isSameThread();
    }

    private static boolean serverReloadOnStack() {
        return StackWalker.getInstance().walk(s -> s.anyMatch(f -> f.getMethodName().equals("reloadResources")
                && f.getClassName().startsWith("net.minecraft.server.")));
    }

    private static void started(MinecraftServer server) {
        if (!Feature.DATA_LOAD_CHECK.on()) {
            return;
        }
        String why = startVerdict(server.getRecipeManager(), newest);
        if (why != null) {
            violation("load #" + newestSeq + " " + why);
        } else {
            Log.info("Data pack load check: the world runs on load #" + newestSeq + ", the newest one");
        }
    }

    /**
     * Why a world may not start on this data, or null when it may.
     * @param worldData  the starting server's data (its recipe manager stands for its whole load)
     * @param newestData the newest load's, whose AddReloadListenerEvent ran last (null: none seen)
     */
    static String startVerdict(Object worldData, Object newestData) {
        if (newestData != null && worldData != newestData) {
            return "ran after the load the world starts on: its reload listeners replaced the static state that world reads";
        }
        return null;
    }

    /** What a violation is told with. */
    public static final class Violation extends IllegalStateException {
        Violation(String msg) {
            super(msg);
        }
    }

    private static void violation(String what) {
        Violation e = new Violation("Data pack load check: " + what);
        Log.error(e.getMessage() + ". NeoForge's loot modifier manager and data maps and mods' static caches now belong"
                + " to that load, not to the world that runs. Report this with the stack below.", e);
        if (strict()) {
            throw e;
        }
    }

    static boolean strict() {
        return !FMLEnvironment.production;
    }
}
