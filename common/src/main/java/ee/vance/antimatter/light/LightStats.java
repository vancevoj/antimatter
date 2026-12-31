package ee.vance.antimatter.light;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/** Light work counters: client (render thread) and server (light worker) propagation time, remesh marks. */
public final class LightStats {
    /** Client light propagation (LevelLightEngine.runLightUpdates on the render thread). */
    public static long clientNs;
    public static long clientRuns;
    public static long clientUpdates;
    /** Worst single client run (a frame spike from light). */
    public static long clientMaxNs;
    /** Light packets applied on the render thread (ClientLevel.pollLightUpdates). */
    public static long pollNs;
    /** Integrated server light propagation (any other thread). */
    public static final AtomicLong serverNs = new AtomicLong();
    public static final AtomicLong serverRuns = new AtomicLong();
    public static final AtomicLong serverUpdates = new AtomicLong();
    /** LevelRenderer.setSectionDirty calls (all causes) and the ones from server light data. */
    public static long dirtyMarks;
    public static long packetSections;
    public static long packetSectionsSame;
    /** Sections server light data would have marked the vanilla way (27 per section) and what we marked. */
    public static long packetMarksVanilla;
    public static long packetMarksOurs;
    /** Duplicate renderer calls skipped within light packet lists, including enableChunkLight. */
    public static long columnMarksSkipped;

    private LightStats() {
    }

    public static void reset() {
        clientNs = 0;
        clientRuns = 0;
        clientUpdates = 0;
        clientMaxNs = 0;
        pollNs = 0;
        serverNs.set(0);
        serverRuns.set(0);
        serverUpdates.set(0);
        dirtyMarks = 0;
        packetSections = 0;
        packetSectionsSame = 0;
        packetMarksVanilla = 0;
        packetMarksOurs = 0;
        columnMarksSkipped = 0;
        workerNs = 0;
        workerRuns = 0;
        workerUpdates = 0;
        workerMaxNs = 0;
        inlineHandoffMaxNs = 0;
        awaitNs = 0;
        awaits = 0;
        awaitMaxNs = 0;
        for (int m = 0; m < AB_MODES; m++) {
            AB_AWAIT_MAX[m] = 0;
            AB_DIRTY[m] = 0;
            AB_CLIENT_MAX[m] = 0;
            AB_SERVER_NS[m].set(0);
            AB_SERVER_UPDATES[m].set(0);
        }
    }

    /** In-run A/B modes: 0 vanilla, 1 the new engine on the render thread, 2 the new engine with the client light worker. */
    public static final int AB_MODES = 3;
    /** Worst single client light run per mode (the render-thread spike). */
    public static final long[] AB_CLIENT_MAX = new long[AB_MODES];
    public static final AtomicLong[] AB_SERVER_NS = {new AtomicLong(), new AtomicLong(), new AtomicLong()};
    public static final AtomicLong[] AB_SERVER_UPDATES = {new AtomicLong(), new AtomicLong(), new AtomicLong()};

    private static int abMode() {
        if (ee.vance.antimatter.core.Feature.LIGHT_ENGINE_BLOCK.on()) {
            return ee.vance.antimatter.core.Feature.LIGHT_ENGINE_CLIENT.on() ? 2 : 1;
        }
        return 0;
    }

    /** The client's render thread, found by name on its first light run. */
    public static volatile Thread renderThread;

    public static void ran(long ns, int updates) {
        int mode = abMode();
        Thread t = Thread.currentThread();
        if (renderThread == null && "Render thread".equals(t.getName())) {
            renderThread = t; // the client's render thread (Minecraft names it)
        }
        boolean client = t == renderThread;
        if (client) {
            AB_CLIENT_MAX[mode] = Math.max(AB_CLIENT_MAX[mode], ns);
        } else {
            AB_SERVER_NS[mode].addAndGet(ns);
            AB_SERVER_UPDATES[mode].addAndGet(updates);
        }
        if (client) {
            clientNs += ns;
            clientRuns++;
            clientUpdates += updates;
            clientMaxNs = Math.max(clientMaxNs, ns);
        } else {
            serverNs.addAndGet(ns);
            serverRuns.incrementAndGet();
            serverUpdates.addAndGet(updates);
        }
    }

    /** Client light batches finished on the light worker (light.engine.client). */
    public static volatile long workerNs;
    public static volatile long workerRuns;
    public static volatile long workerUpdates;
    public static volatile long workerMaxNs;
    /** Render-thread time of the frames that handed the rest to the worker. */
    public static long inlineHandoffMaxNs;
    /** Render-thread waits for a batch in flight before a change to the client's light input. */
    public static long awaitNs;
    public static long awaits;
    public static long awaitMaxNs;

    /** Render thread, when a batch lands. */
    public static void workerRan(long ns, int updates) {
        workerNs += ns;
        workerRuns++;
        workerUpdates += updates;
        workerMaxNs = Math.max(workerMaxNs, ns);
    }

    public static void inlineBeforeWorker(long ns) {
        inlineHandoffMaxNs = Math.max(inlineHandoffMaxNs, ns);
    }

    public static void awaited(long ns) {
        awaitNs += ns;
        awaits++;
        awaitMaxNs = Math.max(awaitMaxNs, ns);
        AB_AWAIT_MAX[abMode()] = Math.max(AB_AWAIT_MAX[abMode()], ns);
    }

    /** Worst render-thread wait for a client light batch per A/B mode. */
    public static final long[] AB_AWAIT_MAX = new long[AB_MODES];
    /** Section remesh marks per A/B mode. */
    public static final long[] AB_DIRTY = new long[AB_MODES];

    /** One remesh mark (LevelRenderer.setSectionDirty), for the A/B. */
    public static void abDirty() {
        AB_DIRTY[abMode()]++;
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        if (!ee.vance.antimatter.core.Feature.LIGHT_PROBE.on()) {
            out.add("Light timings need light.probe=true in config/antimatter.properties (off by default, its hooks cost a little on every light run).");
        }
        out.add(String.format(Locale.ROOT, "Client light: %.1f ms in %d runs (%d updates), worst run %.2f ms; light packets applied %.1f ms",
                clientNs / 1e6, clientRuns, clientUpdates, clientMaxNs / 1e6, pollNs / 1e6));
        out.add(String.format(Locale.ROOT, "Client light worker: %.1f ms in %d batches (%d updates), longest %.2f ms; render-thread waits %d, %.2f ms, worst %.2f ms",
                workerNs / 1e6, workerRuns, workerUpdates, workerMaxNs / 1e6, awaits, awaitNs / 1e6, awaitMaxNs / 1e6));
        out.add(String.format(Locale.ROOT, "Server light: %.1f ms in %d runs (%d updates)", serverNs.get() / 1e6, serverRuns.get(), serverUpdates.get()));
        out.add(String.format(Locale.ROOT, "Section remesh marks: %d in all; server light data: %d sections (%d equal to the client's), marks %d (vanilla rule %d)",
                dirtyMarks, packetSections, packetSectionsSame, packetMarksOurs, packetMarksVanilla));
        if (columnMarksSkipped != 0) {
            out.add("Light packets skipped " + columnMarksSkipped + " repeated section marks.");
        }
        return out;
    }
}
