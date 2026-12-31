package ee.vance.antimatter.boot.stage;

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

    public static String report() {
        return "Model resolution once per object: " + last;
    }
}
