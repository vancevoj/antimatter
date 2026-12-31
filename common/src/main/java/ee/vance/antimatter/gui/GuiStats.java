package ee.vance.antimatter.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Counters for the icon atlas. Render thread only. Totals since the last reset plus a per-second window. */
public final class GuiStats {
    /** Why an item was drawn the vanilla way. */
    public enum Fallback {
        OFF("atlas off"),
        ENV("unusual frame state (projection, fog, shader colour, light map)"),
        POSE("scaled, rotated or sub-pixel pose"),
        LIGHT("non-standard item lighting"),
        MANAGED("managed draw batch"),
        FOIL("enchantment glint"),
        ANIMATED("animated texture"),
        RENDER_TYPE("unknown render type"),
        DENIED("item proved dynamic"),
        OWNED("another mod batches this pass (ImmediatelyFast HUD)"),
        REJECTED("icon failed pixel checks"),
        PENDING("icon being verified"),
        COLLISION("key collision"),
        FULL("atlas full"),
        BUDGET("capture budget for this frame used");

        public final String text;

        Fallback(String text) {
            this.text = text;
        }
    }

    /** Why a captured icon was not accepted. */
    public enum Reject {
        PARTIAL_ALPHA("semi-transparent pixels"),
        OVERFLOW("draws outside its slot"),
        EMPTY("drew nothing"),
        UNSTABLE("changed between samples"),
        TARGET("renderer switched render target");

        public final String text;

        Reject(String text) {
            this.text = text;
        }
    }

    static long hits;
    static long captures;
    static long revalidations;
    static long revalidationFails;
    static long draws;
    static long flushes;
    static long decorationFlushes;
    static long redirected;
    static long resets;
    static final long[] FALLBACK = new long[Fallback.values().length];
    static final long[] REJECT = new long[Reject.values().length];

    // per frame, for averages
    static int frameHits;
    static int frameFallbacks;
    static int frameDraws;
    static long frames;
    static long framesWithIcons;
    static long sumFrameHits;
    static long sumFrameFallbacks;
    static long sumFrameDraws;

    private GuiStats() {
    }

    static void fallback(Fallback f) {
        FALLBACK[f.ordinal()]++;
        frameFallbacks++;
    }

    static void reject(Reject r) {
        REJECT[r.ordinal()]++;
    }

    static void endFrame() {
        if (frameHits + frameFallbacks > 0) {
            framesWithIcons++;
            sumFrameHits += frameHits;
            sumFrameFallbacks += frameFallbacks;
            sumFrameDraws += frameDraws;
        }
        frames++;
        frameHits = 0;
        frameFallbacks = 0;
        frameDraws = 0;
    }

    public static void reset() {
        hits = captures = revalidations = revalidationFails = draws = flushes = decorationFlushes = redirected = resets = 0;
        java.util.Arrays.fill(FALLBACK, 0);
        java.util.Arrays.fill(REJECT, 0);
        frames = framesWithIcons = sumFrameHits = sumFrameFallbacks = sumFrameDraws = 0;
    }

    public static long fallbacks() {
        long n = 0;
        for (long v : FALLBACK) {
            n += v;
        }
        return n;
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add(String.format(Locale.ROOT, "GUI icon atlas: %s, GUI scale %d, %d pages (%.1f MB), %d icons ready, %d pending, %d rejected",
                IconAtlas.enabled ? "on" : "off (runtime)", IconAtlas.scale(), IconAtlas.pageCount(), IconAtlas.megabytes(),
                IconAtlas.count(IconCell.VERIFIED), IconAtlas.count(IconCell.PENDING) + IconAtlas.count(IconCell.SAMPLED),
                IconAtlas.count(IconCell.REJECTED)));
        long total = hits + fallbacks();
        out.add(String.format(Locale.ROOT, "Icons drawn: %d from atlas (%.1f%%), %d vanilla; captures %d (%d redirected by another batcher), re-checks %d (%d failed)",
                hits, total == 0 ? 0 : 100.0 * hits / total, fallbacks(), captures, redirected, revalidations, revalidationFails));
        if (framesWithIcons > 0) {
            out.add(String.format(Locale.ROOT, "Per menu frame: %.1f atlas icons in %.2f draws, %.1f vanilla icons; %d flushes total",
                    (double) sumFrameHits / framesWithIcons, (double) sumFrameDraws / framesWithIcons,
                    (double) sumFrameFallbacks / framesWithIcons, flushes));
        }
        StringBuilder fb = new StringBuilder("Vanilla because: ");
        boolean any = false;
        for (Fallback f : Fallback.values()) {
            if (FALLBACK[f.ordinal()] > 0) {
                fb.append(any ? ", " : "").append(f.text).append(' ').append(FALLBACK[f.ordinal()]);
                any = true;
            }
        }
        if (any) {
            out.add(fb.toString());
        }
        StringBuilder rj = new StringBuilder("Rejected icons: ");
        any = false;
        for (Reject r : Reject.values()) {
            if (REJECT[r.ordinal()] > 0) {
                rj.append(any ? ", " : "").append(r.text).append(' ').append(REJECT[r.ordinal()]);
                any = true;
            }
        }
        if (any) {
            out.add(rj.toString());
        }
        String denied = IconAtlas.deniedSummary(6);
        if (!denied.isEmpty()) {
            out.add("Dynamic items (always vanilla): " + denied);
        }
        return out;
    }
}
