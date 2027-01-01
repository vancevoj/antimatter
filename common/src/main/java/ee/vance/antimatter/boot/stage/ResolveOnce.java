package ee.vance.antimatter.boot.stage;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * {@code boot.resolveOnce}: {@code ModelBakery}'s constructor ends with {@code resolveParents} on every top-level model,
 * one entry per block state. All states of a multipart block share one model object (and many variant states share
 * one too), so vanilla resolves the same object again for every state: on the pack thousands of times, with mods'
 * custom geometry (Mantle's connected models) walked each time. Resolution is idempotent by construction: parent
 * links are set once and never again ({@code parent == null} guards the loop), model lookups after the first return
 * the cached object, and vanilla itself resolves a shared model many times through different parents, so custom
 * geometry already has to accept repeats. Each object is resolved once, at its first place in vanilla's order.
 */
public final class ResolveOnce {
    private static volatile String last = "not run";

    private ResolveOnce() {
    }

    public static Collection<?> distinct(Collection<?> models) {
        if (!Feature.BOOT_RESOLVE_ONCE.on()) {
            return models;
        }
        try {
            long t0 = System.nanoTime();
            Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>(models.size()));
            List<Object> out = new ArrayList<>(models.size());
            for (Object m : models) {
                if (seen.add(m)) {
                    out.add(m);
                }
            }
            last = String.format("%d top-level entries, %d distinct model objects resolved (%.1f ms to list); dependency loads skipped for %d repeat states",
                    models.size(), out.size(), (System.nanoTime() - t0) / 1e6, depSkips.get());
            Log.info("Model resolution: " + last);
            return out;
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_RESOLVE_ONCE, t);
            return models;
        }
    }

    private static final java.util.concurrent.atomic.AtomicLong depSkips = new java.util.concurrent.atomic.AtomicLong();

    /**
     * {@code registerModelAndLoadDependencies} for a vanilla multipart or multi-variant object it already handled in
     * this bakery: its dependency set is a pure function of the object and every location in it is in the bakery's
     * cache since the first time, so vanilla's loop would only look them up again. True when the loop can be skipped.
     */
    public static boolean alreadyLoaded(Set<Object> seen, Object model, java.util.Map<?, ?> cache, Object bakery) {
        if (!Feature.BOOT_RESOLVE_ONCE.on() || model == null) {
            return false;
        }
        Class<?> c = model.getClass();
        if (c != net.minecraft.client.renderer.block.model.multipart.MultiPart.class && c != net.minecraft.client.renderer.block.model.MultiVariant.class) {
            return false;
        }
        try {
            synchronized (seen) {
                if (seen.add(model)) {
                    return false;
                }
            }
            depSkips.incrementAndGet();
            return true;
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_RESOLVE_ONCE, t);
            return false;
        }
    }

    public static String report() {
        return "Model resolution once per object: " + last;
    }
}
