package ee.vance.antimatter.memory;

import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One baked multipart model per multipart definition.
 *
 * <p>Every state of a multipart block (fences, walls, panes, redstone, mods' pipes and cables) points at the same
 * unbaked MultiPart, and ModelBakery bakes each state's model location separately: a new MultiPartBakedModel per
 * state, with its own selector list of (predicate, model) pairs and freshly built predicates. On the pack: 264 k
 * multipart models, 3.3 M pairs and 3.9 M predicate lambdas, about 190 MB. Inside one ModelBakery.bakeModels pass the
 * bake of one MultiPart with one model state gives the same result for every state (same selectors, same sub-models
 * from the bakery's cache, same sprites), so the first one is kept and handed to the others, the way vanilla already
 * shares one baked variant model between all states that use it. The shared model's per-state selector cache is made
 * synchronized, since chunk builder threads now meet in one model.
 */
public final class MultipartShare {
    private static final ThreadLocal<Map<Object, Map<Object, Object>>> PASS = new ThreadLocal<>();
    private static final AtomicLong BAKED = new AtomicLong(), SHARED = new AtomicLong();

    private MultipartShare() {
    }

    public static void begin() {
        PASS.set(new IdentityHashMap<>());
    }

    public static void end() {
        PASS.remove();
    }

    /** The model already baked in this pass for this multipart and model state, or null. */
    public static Object get(Object multipart, Object modelState) {
        Map<Object, Map<Object, Object>> m = PASS.get();
        if (m == null) {
            return null;
        }
        Map<Object, Object> byState = m.get(multipart);
        Object r = byState == null ? null : byState.get(modelState);
        if (r != null) {
            SHARED.incrementAndGet();
        }
        return r;
    }

    public static void put(Object multipart, Object modelState, Object baked) {
        Map<Object, Map<Object, Object>> m = PASS.get();
        if (m == null || baked == null) {
            return;
        }
        BAKED.incrementAndGet();
        m.computeIfAbsent(multipart, k -> new IdentityHashMap<>()).put(modelState, baked);
    }

    /** Lazy bakes (LazyModels): this map, kept by the bakery and used under its lock, is the pass. Returns the previous one. */
    public static Map<Object, Map<Object, Object>> enter(Map<Object, Map<Object, Object>> m) {
        Map<Object, Map<Object, Object>> prev = PASS.get();
        if (m == null) {
            PASS.remove();
        } else {
            PASS.set(m);
        }
        return prev;
    }

    public static void exit(Map<Object, Map<Object, Object>> prev) {
        if (prev == null) {
            PASS.remove();
        } else {
            PASS.set(prev);
        }
    }

    public static boolean inPass() {
        return PASS.get() != null;
    }

    public static String line() {
        return String.format(Locale.ROOT, "Multipart models: %d baked, %d states got an already baked one", BAKED.get(), SHARED.get());
    }
}
