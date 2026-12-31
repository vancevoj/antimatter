package ee.vance.antimatter.modern;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Layers of the interface ({@code gui.spriteBatch}). Every picture, text and item of the interface goes onto the lowest
 * layer above everything it touches, and the game compares it with every earlier one, object by object, to find that
 * layer: hundreds times hundreds in a menu full of items. Here every layer keeps the edges of what lies on it as plain
 * numbers, with one box around them all. The layer found is the same. Render thread.
 */
public final class GuiLayers {
    private static final int CHECKS = 3000;
    private static final List<int[]> SPARE = new ArrayList<>();
    private static int checked;
    private static long asked, passed;

    private GuiLayers() {
    }

    /** Something with these edges went onto a layer. The first four numbers of a layer are the box around everything. */
    public static void mark(GuiRenderState.Node n, ScreenRectangle b) {
        if (b == null) return;
        int[] a = n.antimatter$boxes;
        int u = n.antimatter$used, l = b.left(), t = b.top(), r = b.right(), d = b.bottom();
        if (a == null) {
            synchronized (SPARE) { // the drawing half gives them back while the next frame is read (Lane)
                a = n.antimatter$boxes = SPARE.isEmpty() ? new int[256] : SPARE.removeLast();
            }
            a[0] = l;
            a[1] = t;
            a[2] = r;
            a[3] = d;
            u = 4;
        } else {
            if (u == a.length) a = n.antimatter$boxes = Arrays.copyOf(a, u * 2);
            a[0] = Math.min(a[0], l);
            a[1] = Math.min(a[1], t);
            a[2] = Math.max(a[2], r);
            a[3] = Math.max(a[3], d);
        }
        a[u] = l;
        a[u + 1] = t;
        a[u + 2] = r;
        a[u + 3] = d;
        n.antimatter$used = u + 4;
    }

    private static boolean touched(GuiRenderState.Node n, int l, int t, int r, int d) {
        int[] a = n.antimatter$boxes;
        if (a == null) return false;
        asked++;
        if (!(a[0] < r && a[2] > l && a[1] < d && a[3] > t)) {
            passed++;
            return false;
        }
        for (int i = n.antimatter$used - 4; i >= 4; i -= 4) if (a[i] < r && a[i + 2] > l && a[i + 1] < d && a[i + 3] > t) return true;
        return false;
    }

    /** {@code GuiRenderState.navigateToAboveHighestElementWithIntersectingBounds}. */
    public static void navigate(GuiRenderState s, ScreenRectangle b, Runnable game) {
        int l = b.left(), t = b.top(), r = b.right(), d = b.bottom();
        GuiRenderState.Node n = s.strata.getLast();
        while (n.up != null) n = n.up;
        boolean found;
        while (!(found = touched(n, l, t, r, d)) && n.parent != null) n = n.parent;
        if (checked < CHECKS) {
            checked++;
            game.run();
            if (s.current != (found ? n.up : n)) Guard.disable(Feature.HUD_BATCH, "another layer came out than the game's");
            return;
        }
        s.current = n;
        if (found) s.up();
    }

    /** The frame is done: its numbers are free for the next one. */
    public static void done(GuiRenderState s) {
        for (GuiRenderState.Node n : s.strata) for (; n != null; n = n.up) {
            if (n.antimatter$boxes != null) synchronized (SPARE) {
                if (SPARE.size() < 64) SPARE.add(n.antimatter$boxes);
            }
            n.antimatter$boxes = null;
        }
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Interface layers: %s, %d layers looked at, %d passed by their outer box, %d compared with the game's", Feature.HUD_BATCH.on() ? "by numbers" : "off", asked, passed, checked);
    }
}
