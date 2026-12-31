package ee.vance.antimatter.boot;

import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Unit;
import net.minecraft.util.profiling.ProfilerFiller;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ordering guarantees of the two-phase reload, with listeners that record what they see. */
class SplitReloadTest {
    private static final List<String> LOG = Collections.synchronizedList(new ArrayList<>());

    /** A listener that prepares on the background executor and applies on the game executor, like vanilla ones. */
    record Listener(String name, long prepareMs) implements PreparableReloadListener {
        @Override
        public CompletableFuture<Void> reload(PreparationBarrier barrier, ResourceManager rm, ProfilerFiller p1, ProfilerFiller p2,
                                              Executor bg, Executor game) {
            return CompletableFuture.runAsync(() -> {
                        sleep(prepareMs);
                        LOG.add("prep " + name);
                    }, bg)
                    .thenCompose(barrier::wait)
                    .thenRunAsync(() -> LOG.add("apply " + name), game);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void earlyGroupFinishesFirstAndOrderHoldsInsideEachGroup() throws Exception {
        LOG.clear();
        // Registration order mixes the groups the way vanilla does (models between fonts and GUI sprites).
        List<PreparableReloadListener> ls = List.of(new Listener("mods", 30), new Listener("lang", 5), new Listener("models", 200),
                new Listener("fonts", 10), new Listener("entityModels", 1), new Listener("gui", 5), new Listener("modListener", 50));
        Set<String> early = Set.of("mods", "lang", "fonts", "gui");
        ExecutorService bg = Executors.newFixedThreadPool(4);
        ExecutorService late = Executors.newFixedThreadPool(2);
        ConcurrentLinkedQueue<Runnable> gameQueue = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Runnable> lateGameQueue = new ConcurrentLinkedQueue<>();
        SplitReload r = new SplitReload(null, ls, l -> early.contains(((Listener) l).name()), bg, late, gameQueue::add, lateGameQueue::add,
                CompletableFuture.completedFuture(Unit.INSTANCE), null);
        // It leaves vanilla's SimpleReloadInstance.create in place of the vanilla instance: a foreign hook on create's
        // return (the load window, Moonlight, Fabric API) gets a real instance whose done() is the first phase.
        net.minecraft.server.packs.resources.ReloadInstance asVanilla = r;
        assertTrue(asVanilla instanceof net.minecraft.server.packs.resources.SimpleReloadInstance<?>, "a SimpleReloadInstance, as create's of call returns");
        java.util.concurrent.atomic.AtomicBoolean hookSawEnd = new java.util.concurrent.atomic.AtomicBoolean();
        asVanilla.done().whenComplete((v, e) -> hookSawEnd.set(true));
        assertTrue(asVanilla.getActualProgress() >= 0f);
        // Pump the game thread: early applies run from the main queue, late ones from the budgeted queue.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        boolean earlySeenBeforeLate = false;
        while (!r.lateDone().isDone() && System.nanoTime() < deadline) {
            Runnable t = gameQueue.poll();
            if (t != null) {
                t.run();
                continue;
            }
            if (r.done().isDone() && !earlySeenBeforeLate) {
                earlySeenBeforeLate = !LOG.contains("apply models");
            }
            t = lateGameQueue.poll();
            if (t != null) {
                t.run();
            } else {
                sleep(1);
            }
        }
        bg.shutdown();
        late.shutdown();
        assertTrue(r.done().isDone() && r.lateDone().isDone(), "both phases finish");
        assertTrue(hookSawEnd.get(), "a hook on create's return saw the first phase end");
        assertTrue(earlySeenBeforeLate, "the first phase completes before any late apply: " + LOG);
        List<String> applies = LOG.stream().filter(s -> s.startsWith("apply ")).map(s -> s.substring(6)).toList();
        assertEquals(List.of("mods", "lang", "fonts", "gui", "models", "entityModels", "modListener"), applies, "early applies in order, then late applies in order");
        int lastEarlyApply = LOG.indexOf("apply gui");
        for (String n : List.of("mods", "lang", "fonts", "gui")) {
            assertTrue(LOG.indexOf("prep " + n) < LOG.indexOf("apply mods"), "every early preparation before the first early apply");
        }
        for (String n : List.of("models", "entityModels", "modListener")) {
            assertTrue(LOG.indexOf("prep " + n) < LOG.indexOf("apply models"), "every late preparation before the first late apply");
            assertTrue(LOG.indexOf("apply " + n) > lastEarlyApply, "late applies after every early apply");
        }
    }
}
