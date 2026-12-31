package ee.vance.antimatter.frame;

import java.util.List;

/**
 * Whether vanilla's visible section list may have changed since a reader last walked it, so per-frame walks over
 * thousands of sections (render distance 12: about 4,700) run only when the camera or the graph changed the list.
 * Vanilla writes the list in three places: {@code applyFrustum} (clear and refill, bumps {@link #refills}), the
 * occlusion graph's partial updates (adds: the size grows) and {@code setLevel}/{@code allChanged} (clear: the size
 * drops). Render thread only.
 */
public final class VisibleSections {
    private static int refills;

    private VisibleSections() {
    }

    /** {@code LevelRenderer.applyFrustum} HEAD. */
    public static void refilled() {
        refills++;
    }

    /** How many times vanilla has refilled the list (applyFrustum). */
    public static int refills() {
        return refills;
    }

    // frame.lessGarbage: a refill that leaves exactly the sections the last refill left keeps that refill's number, so
    // every reader keyed on the stamp keeps what it made from them (the occlusion gather, lists and boxes, the section
    // lists, the animation and cull marks). Kept only when nothing was added since that refill either: the list was
    // exactly that content before this refill too, so no stamp a reader ever saw stood for different sections.
    private static Object[] last = new Object[0];
    private static int lastN = -1;
    private static int lastRefills;
    private static boolean headSame;
    public static long kept;
    public static long changed;

    /** {@code LevelRenderer.setLevel} and {@code allChanged}: the list is cleared and filled again by other paths. */
    public static void cleared() {
        lastN = -1;
    }

    /** {@code LevelRenderer.applyFrustum} HEAD: the list still holds exactly what the last refill left. */
    public static void refillHead(it.unimi.dsi.fastutil.objects.ObjectArrayList<?> list) {
        headSame = ee.vance.antimatter.core.Feature.FRAME_GARBAGE.on() && lastN >= 0 && same(list);
    }

    /** {@code LevelRenderer.applyFrustum} RETURN: the same sections again keep the last refill's number. */
    public static void refillDone(it.unimi.dsi.fastutil.objects.ObjectArrayList<?> list) {
        if (headSame && same(list)) {
            refills = lastRefills;
            kept++;
        } else {
            int n = list.size();
            if (last.length < n) {
                last = new Object[Math.max(n, last.length * 2)];
            }
            Object[] e = list.elements();
            System.arraycopy(e, 0, last, 0, n);
            java.util.Arrays.fill(last, n, Math.max(n, lastN), null);
            lastN = n;
            lastRefills = refills;
            changed++;
        }
        headSame = false;
    }

    private static boolean same(it.unimi.dsi.fastutil.objects.ObjectArrayList<?> list) {
        int n = list.size();
        if (n != lastN) {
            return false;
        }
        Object[] e = list.elements();
        Object[] l = last;
        for (int i = 0; i < n; i++) {
            if (e[i] != l[i]) {
                return false;
            }
        }
        return true;
    }

    /** A stamp of the list as it is now: equal stamps mean the same sections. */
    public static long stamp(List<?> visible) {
        return ((long) refills << 32) | (visible == null ? 0 : visible.size());
    }
}
