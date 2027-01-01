package ee.vance.antimatter.worldgen;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.sim.ForeignMixins;
import net.minecraft.Util;
import net.minecraft.world.level.chunk.ChunkAccess;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/**
 * Vanilla runs every chunk step through one "worldgen" mailbox: one step at a time, machine wide. Only biomes and
 * noise leave it (they return a future on the background pool). Surface and carvers are pure per chunk steps too:
 * they write only the chunk being generated, and read only state that the step's dependencies froze before it
 * started (the chunk's own noise, neighbour biomes, structure starts and references). So they can run the way noise
 * already runs: on the background pool, with the chunk's status promoted when the future completes. The generation
 * task waits on that future exactly as it waits on noise, so neighbours see the same states at the same steps.
 *
 * <p>Structure starts (separate switch) write only the chunk's own start map; template, noise and placement caches
 * they read are concurrent maps already, and the structure index update ({@code onStructureStartsAvailable}) is
 * queued to the server thread by vanilla itself.
 */
public final class ParallelSteps {
    static final String TASKS = net.minecraft.world.level.chunk.status.ChunkStatus.class.getName();
    /** The steps that may leave the mailbox. */
    public enum Step {
        STARTS("structure starts"), SURFACE("surface"), CARVERS("carvers");

        final String label;
        final LongAdder count = new LongAdder();
        final LongAdder ns = new LongAdder();

        Step(String label) {
            this.label = label;
        }
    }

    public static final LongAdder INLINE = new LongAdder();
    private static volatile boolean checked;

    private ParallelSteps() {
    }

    /** Whether the step may leave the mailbox now (feature on, nobody else changes these steps). */
    public static boolean active() {
        if (!Feature.WORLDGEN_PARALLEL.on()) {
            return false;
        }
        if (!checked) {
            check();
        }
        return Feature.WORLDGEN_PARALLEL.on();
    }

    private static synchronized void check() {
        if (checked) {
            return;
        }
        try {
            String other = ForeignMixins.touching(TASKS, Set.of("generate"));
            if (other != null) {
                Guard.disable(Feature.WORLDGEN_PARALLEL, "another mod changes the surface or carver step (" + other + ")");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_PARALLEL, t);
        }
        checked = true;
    }

    /** Structure starts too: needs this feature's mixins and the starts switch. */
    public static boolean startsActive() {
        return Feature.WORLDGEN_PARALLEL.on() && active();
    }

    /**
     * Runs {@code body} (the vanilla step, which returns an already completed future) on the background pool.
     * If the pool refuses the task, the step runs inline as vanilla would.
     */
    public static <T> CompletableFuture<T> offload(Supplier<CompletableFuture<T>> body, Step step) {
        try {
            return CompletableFuture.supplyAsync(() -> {
                long t0 = System.nanoTime();
                CompletableFuture<T> f = body.get();
                step.ns.add(System.nanoTime() - t0);
                step.count.increment();
                return f;
            }, Util.backgroundExecutor()).thenCompose(f -> f);
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_PARALLEL, t);
            INLINE.increment();
            return body.get();
        }
    }

    public static String line() {
        String state = Feature.WORLDGEN_PARALLEL.on() ? "on" : (Guard.blocked(Feature.WORLDGEN_PARALLEL) ? "stepped aside" : "off");
        StringBuilder b = new StringBuilder("parallel steps: ").append(state)
                .append(", structure starts ").append(Feature.WORLDGEN_PARALLEL.on() ? "on" : "off").append("; off the worldgen queue:");
        for (Step st : Step.values()) {
            long n = st.count.sum();
            b.append(String.format(" %s %d (%.2f ms avg)", st.label, n, n == 0 ? 0.0 : st.ns.sum() / 1e6 / n));
        }
        if (INLINE.sum() > 0) {
            b.append(", inline fallbacks ").append(INLINE.sum());
        }
        return b.toString();
    }

    static void log(String s) {
        Log.info(s);
    }
}
