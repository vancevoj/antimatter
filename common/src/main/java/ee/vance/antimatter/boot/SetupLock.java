package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * One write at a time into vanilla's shared registries that are plain hash maps ({@code boot.setupLock}).
 *
 * <p>Forge runs every mod's construction, common setup, client setup, IMC and load complete listeners in parallel
 * (one task per mod on a thread pool). Many mods still register entity renderers, item properties, dispenser
 * behaviours, flammable blocks and the like straight into vanilla's static maps from those listeners, instead of
 * Forge's events or {@code enqueueWork}. Two such writes at the same moment corrupt the map: the crash seen on the
 * the large test modpack pack was {@code ArrayIndexOutOfBoundsException: Index 1024 out of bounds for length 513} in
 * {@code Object2ObjectOpenHashMap.rehash} under {@code EntityRenderers.register}. Forge already made some of these
 * maps safe (block entity renderers, render layers, argument types, key mappings); the rest are wrapped here.
 *
 * <p>Exact: each write runs unchanged, only never two at once; the result is the one some serial order of the same
 * writes gives, and the parallel dispatch may already produce any order. One lock for all of them, so no lock order
 * between registries exists. A write that waits 10 s (a deadlock through foreign code inside a write) gives up the
 * lock for that call and runs as vanilla would, with one log line.
 */
public final class SetupLock {
    /** Every guarded write, for the counters. The mixins in {@code mixin.setuplock} pass one of these. */
    public enum Site {
        ENTITY_RENDERERS("EntityRenderers.register"),
        ITEM_PROPERTIES("ItemProperties.register"),
        ITEM_PROPERTIES_GENERIC("ItemProperties.registerGeneric"),
        SIGN_MATERIALS("Sheets.addWoodType"),
        PARTICLE_PROVIDERS("ParticleEngine.register"),
        BLOCK_COLORS("BlockColors.register"),
        ITEM_COLORS("ItemColors.register"),
        DISPENSER("DispenserBlock.registerBehavior"),
        FLAMMABLE("FireBlock.setFlammable"),
        FLOWER_POT("FlowerPotBlock.addPlant"),
        GAME_RULES("GameRules.register"),
        WOOD_TYPES("WoodType.register"),
        BLOCK_SET_TYPES("BlockSetType.register"),
        SUGGESTION_PROVIDERS("SuggestionProviders.register"),
        SELECTOR_OPTIONS("EntitySelectorOptions.register");

        final String label;
        final AtomicInteger calls = new AtomicInteger();
        /** Calls that found another thread inside a guarded write: each one was a race before. */
        final AtomicInteger waited = new AtomicInteger();

        Site(String label) {
            this.label = label;
        }
    }

    private static final class Lock extends ReentrantLock {
        String ownerName() {
            Thread t = getOwner();
            return t == null ? "none" : t.getName();
        }
    }

    private static final Lock LOCK = new Lock();
    private static final AtomicLong WAIT_NS = new AtomicLong();
    private static final AtomicLong MAX_WAIT_NS = new AtomicLong();
    private static final AtomicInteger GAVE_UP = new AtomicInteger();
    private static final AtomicBoolean LOGGED = new AtomicBoolean();
    private static volatile long timeoutNs = TimeUnit.SECONDS.toNanos(10);

    private SetupLock() {
    }

    /**
     * Before a guarded write. Returns whether this call holds the lock (then {@link #exit()} must follow in a finally).
     * False when the feature is off or after a give-up: the write then runs as in vanilla.
     */
    public static boolean enter(Site site) {
        if (!Feature.BOOT_SETUP_LOCK.on()) {
            return false;
        }
        site.calls.incrementAndGet();
        if (LOCK.tryLock()) {
            return true;
        }
        site.waited.incrementAndGet();
        long start = System.nanoTime();
        boolean got = false;
        try {
            got = LOCK.tryLock(timeoutNs, TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        long waited = System.nanoTime() - start;
        WAIT_NS.addAndGet(waited);
        MAX_WAIT_NS.accumulateAndGet(waited, Math::max);
        if (!got) {
            GAVE_UP.incrementAndGet();
            Log.warn("Setup lock: " + site.label + " on " + Thread.currentThread().getName() + " waited "
                    + TimeUnit.NANOSECONDS.toMillis(waited) + " ms for " + LOCK.ownerName() + ", running this write unguarded");
        }
        return got;
    }

    public static void exit() {
        LOCK.unlock();
    }

    /** Whether the current thread is inside a guarded write (lab check of hook nesting). */
    public static boolean heldByCurrentThread() {
        return LOCK.isHeldByCurrentThread();
    }

    static void timeoutForTest(long ns) {
        timeoutNs = ns;
    }

    static void resetForTest() {
        for (Site s : Site.values()) {
            s.calls.set(0);
            s.waited.set(0);
        }
        WAIT_NS.set(0);
        MAX_WAIT_NS.set(0);
        GAVE_UP.set(0);
        LOGGED.set(false);
        timeoutNs = TimeUnit.SECONDS.toNanos(10);
    }

    static int calls(Site s) {
        return s.calls.get();
    }

    static int waited(Site s) {
        return s.waited.get();
    }

    static int gaveUp() {
        return GAVE_UP.get();
    }

    /** One line when Forge's last loading step is done (client and server). */
    public static void loadingDone() {
        if (Feature.BOOT_SETUP_LOCK.on() && LOGGED.compareAndSet(false, true)) {
            Log.info(summary());
        }
    }

    static String summary() {
        int calls = 0;
        int waited = 0;
        StringBuilder used = new StringBuilder();
        for (Site s : Site.values()) {
            int c = s.calls.get();
            if (c == 0) {
                continue;
            }
            calls += c;
            waited += s.waited.get();
            used.append(used.isEmpty() ? "" : ", ").append(s.label).append(' ').append(c);
            if (s.waited.get() > 0) {
                used.append(" (").append(s.waited.get()).append(" waited)");
            }
        }
        return String.format("Setup lock: %d writes into shared vanilla registries, %d of them arrived during another"
                        + " thread's write and waited (%.2f ms in all, longest %.2f ms)%s%s", calls, waited, WAIT_NS.get() / 1e6,
                MAX_WAIT_NS.get() / 1e6, GAVE_UP.get() > 0 ? ", " + GAVE_UP.get() + " gave up" : "",
                used.isEmpty() ? "" : ": " + used);
    }

    /** Lines for /antimatter boot. */
    public static List<String> report() {
        List<String> out = new ArrayList<>();
        if (Feature.BOOT_SETUP_LOCK.on()) {
            out.add(summary());
        }
        return out;
    }
}
