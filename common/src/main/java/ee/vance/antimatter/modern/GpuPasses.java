package ee.vance.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.commands.RenderPass;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

/** Which part of a frame costs how much on the GPU: a time mark at every pass and every named group in it. Off unless somebody asks. */
public final class GpuPasses {
    private static final int FRAMES = 6, MARKS = 160;
    public static boolean on = false;
    private static GpuQueryPool pool;
    private static final List<List<String>> names = new ArrayList<>();
    private static final Map<String, double[]> sums = new HashMap<>();
    private static int slot;
    private static String pass = "";
    /** Added to the names of groups: land is drawn in two steps (Occlusion). */
    public static String step = "";

    private GpuPasses() {
    }

    private static int next(String name) {
        if (pool == null) {
            pool = RenderSystem.getDevice().createTimestampQueryPool(FRAMES * MARKS);
            for (int i = 0; i < FRAMES; i++) names.add(new ArrayList<>());
        }
        List<String> mine = names.get(slot);
        if (mine.size() >= MARKS) return -1;
        mine.add(name);
        return slot * MARKS + mine.size() - 1;
    }

    public static void begin(CommandEncoder encoder, String label) {
        pass = label;
        int i = next(label);
        if (i >= 0) encoder.writeTimestamp(pool, i);
    }

    public static void end(CommandEncoder encoder) {
        int i = next("between passes");
        if (i >= 0) encoder.writeTimestamp(pool, i);
    }

    private static RenderPass open;

    /** A mark of our own between the draws of a pass, also where commands went past the game's code. */
    static void mark(String label) {
        if (on && open != null) group(open, label);
    }

    public static void group(RenderPass p, String label) {
        open = p;
        int i = next(label == null ? pass : pass + " / " + label + step);
        if (i >= 0) p.writeTimestamp(pool, i);
    }

    /** After a frame was sent: the oldest frame's marks are read. */
    public static void frame() {
        if (pool == null) return;
        slot = (slot + 1) % FRAMES;
        List<String> old = names.get(slot);
        if (old.size() > 1) {
            OptionalLong[] t = pool.getValues(slot * MARKS, old.size());
            double unit = RenderSystem.getDevice().getDeviceInfo().timestampPeriod() / 1e6;
            boolean all = true;
            for (OptionalLong v : t) all &= v.isPresent();
            if (all) {
                for (int i = 0; i + 1 < t.length; i++) {
                    double[] s = sums.computeIfAbsent(old.get(i), k -> new double[2]);
                    s[0] += (t[i + 1].getAsLong() - t[i].getAsLong()) * unit;
                    s[1]++;
                }
            }
        }
        old.clear();
    }
}
