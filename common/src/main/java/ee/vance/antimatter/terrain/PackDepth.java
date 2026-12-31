package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.gpu.TimerPool;
import org.lwjgl.opengl.GL11C;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * With a shader pack, a texel of land costs far more than a corner of it, and most of what is drawn ends up behind
 * something nearer. So each layer settles its depth first, with a copy of the pack's program that writes nothing else
 * (the driver throws out all of the lighting), and is then lit where that depth is met exactly: once for every texel
 * that can be seen. Same corners, same tests, same colours.
 *
 * <p>Where little is hidden, twice the corners cost more than they save. The graphics card's own clock decides: every
 * few seconds some frames go the other way, and the faster one stays. Render thread.
 */
final class PackDepth {
    /** Fragment outputs become plain variables. */
    private static final Pattern OUT = Pattern.compile("(?:layout\\s*\\([^)]*\\)\\s*)?\\bout\\s+((?:lowp|mediump|highp)\\s+)?(float|int|uint|[iu]?vec[234])\\s+(\\w+)\\s*(\\[[^\\]]*\\])?\\s*;");
    private static final Pattern LEFT = Pattern.compile("layout\\s*\\([^)]*\\)\\s*out\\b");
    static final String INVARIANT = "invariant gl_Position;\n";

    private static final int LOOK_EVERY = 300, LOOK = 12, SETTLE = 3;

    private PackDepth() {
    }

    /** The same fragment source without outputs, or null when it is not understood. */
    static String withoutOutputs(String fsh) {
        Matcher m = OUT.matcher(fsh);
        StringBuilder b = new StringBuilder();
        int n = 0;
        while (m.find()) {
            n++;
            m.appendReplacement(b, Matcher.quoteReplacement(m.group(2) + " " + m.group(3) + (m.group(4) == null ? "" : m.group(4)) + ";"));
        }
        m.appendTail(b);
        String s = b.toString();
        return n == 0 || LEFT.matcher(s).find() ? null : s;
    }

    /** A pack's program for an opaque layer whose only effect are its outputs. {@code soon}: the pack is not drawn with yet. */
    static boolean wanted(net.minecraft.client.renderer.ShaderInstance shader, boolean soon) {
        ShaderBridge.Host h = ShaderBridge.host();
        return Feature.PACK_DEPTH.on() && (soon || ShaderBridge.packActive()) && h != null && h.onlyOutputs(shader);
    }

    // ---------------------------------------------------------------- which way

    private static boolean first = true;
    private static boolean thisFrame, looking, inFrame;
    private static int frame, since;
    private static double withNs, withoutNs;

    /** Before the first opaque layer. */
    static void begin(boolean possible) {
        inFrame = possible;
        if (!possible) {
            thisFrame = false;
            return;
        }
        int k = ++frame % LOOK_EVERY;
        boolean look = k < LOOK;
        if (look != looking) since = 0;
        looking = look;
        since++;
        thisFrame = looking != first;
        Clock.begin(thisFrame, since > SETTLE);
        if (k == LOOK + 8 && withNs > 0 && withoutNs > 0) decide();
    }

    /** After the last opaque layer. */
    static void end() {
        if (inFrame) Clock.end();
        inFrame = false;
    }

    private static void decide() {
        boolean better = first ? withNs <= withoutNs * 1.02 : withNs < withoutNs * .97;
        if (better != first) {
            first = better;
            since = 0;
            Log.info(String.format(Locale.ROOT, "Terrain with a pack: %s (%.2f against %.2f ms)", first ? "depth first" : "in one go", withNs / 1e6, withoutNs / 1e6));
        }
    }

    static boolean on() {
        return thisFrame;
    }

    /** Another pack or another world: both ways are looked at again. */
    static void forget() {
        withNs = withoutNs = 0;
        first = true;
        frame = 0;
    }

    private static final class Clock {
        private static final int RING = 6;
        private static final boolean[] issued = new boolean[RING], way = new boolean[RING], counts = new boolean[RING];
        private static TimerPool pool;
        private static int slot;
        private static boolean open, tried;

        static void begin(boolean depthFirst, boolean count) {
            if (!tried) {
                tried = true;
                if (Gpu.device().caps().timestamps) pool = Gpu.device().createTimerPool(2 * RING);
            }
            open = false;
            if (pool == null) return;
            int s = slot % RING;
            if (issued[s]) {
                if (!pool.available(2 * s + 1)) return;
                double ns = pool.valueNs(2 * s + 1) - pool.valueNs(2 * s);
                issued[s] = false;
                if (counts[s] && ns > 0 && ns < 1e8) {
                    if (way[s]) withNs = withNs == 0 ? ns : withNs + .12 * (ns - withNs);
                    else withoutNs = withoutNs == 0 ? ns : withoutNs + .12 * (ns - withoutNs);
                }
            }
            way[s] = depthFirst;
            counts[s] = count;
            Gpu.device().encoder().writeTimestamp(pool, 2 * s);
            open = true;
        }

        static void end() {
            if (!open) return;
            open = false;
            int s = slot++ % RING;
            Gpu.device().encoder().writeTimestamp(pool, 2 * s + 1);
            issued[s] = true;
        }
    }

    // ---------------------------------------------------------------- the two halves of a layer

    static void depth() {
        RenderSystem.colorMask(false, false, false, false);
    }

    static void colour() {
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthFunc(GL11C.GL_EQUAL);
        RenderSystem.depthMask(false);
    }

    static void done() {
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthFunc(GL11C.GL_LEQUAL);
        RenderSystem.depthMask(true);
    }
}
