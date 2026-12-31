package ee.vance.antimatter.frame;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.sectionpick.FrustumPickAccess;
import ee.vance.antimatter.mixin.sectionpick.NodePickAccess;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Which sections are in view ({@code terrain.sectionPick}). Each time the camera turns, vanilla walks a linked set of
 * every reachable section (tens of thousands at long render distances), fetches its box and tests it against six
 * planes. Every section is a cube of 16 blocks, so the test is one multiplication per axis and plane plus a constant:
 * here the positions lie in plain arrays that the processor works through many at a time. Only a section that touches
 * the edge of the view is tested by vanilla's own code, so the answer and its order are vanilla's.
 */
public final class SectionPick {
    /** Blocks around a plane in which vanilla's own test decides; far above any rounding error of either side. */
    private static final float EDGE = 0.02F;

    private static LinkedHashSet<?> set;
    private static RenderSection[] sections = new RenderSection[0];
    private static float[] x = new float[0], y = new float[0], z = new float[0], depth = new float[0];
    private static int count, baseX, baseY, baseZ;
    private static int moves, movesSeen;
    private static int ready;
    private static long picks;

    private SectionPick() {
    }

    /** A section was given another place in the world. */
    public static void moved() {
        moves++;
    }

    /** Fills the list like vanilla's loop, or returns false with the list untouched. */
    public static boolean pick(LinkedHashSet<?> nodes, Frustum frustum, List<RenderSection> out) {
        if (!Feature.SECTION_PICK.on() || frustum.getClass() != Frustum.class || nodes.size() < 128 || !RenderSystem.isOnRenderThread() || ready <= 0 && !ready()) return false;
        try {
            follow(nodes);
            measure(frustum);
            if (picks < 32 || (picks & 1023) == 0) {
                if (!verify(nodes, frustum)) return false;
            }
            picks++;
            float[] d = depth;
            RenderSection[] s = sections;
            for (int i = 0, n = count; i < n; i++) {
                float v = d[i];
                if (v > EDGE) out.add(s[i]);
                else if (v >= -EDGE && near(frustum, s[i])) out.add(s[i]);
            }
            return true;
        } catch (Throwable t) {
            Guard.fail(Feature.SECTION_PICK, t);
            return false;
        }
    }

    private static boolean near(Frustum f, RenderSection s) {
        return f.isVisible(s.getBoundingBox());
    }

    /** Keeps the arrays equal to the set. Vanilla only ever adds to a set it has published. */
    private static void follow(LinkedHashSet<?> nodes) {
        int n = nodes.size();
        if (nodes == set && moves == movesSeen && n >= count) {
            if (n == count) return;
            room(n);
            int i = n - 1;
            for (var order = ((net.minecraft.client.renderer.SectionOcclusionGraph.Nodes) (Object) nodes).order; i >= count; i--) put(i, order.get(i));
            count = n;
            return;
        }
        room(n);
        set = nodes;
        movesSeen = moves;
        int i = 0;
        for (Object o : nodes) {
            if (i == 0) {
                BlockPos p = ((NodePickAccess) o).antimatter$section().getOrigin();
                baseX = p.getX();
                baseY = p.getY();
                baseZ = p.getZ();
            }
            put(i++, o);
        }
        if (n < count) Arrays.fill(sections, n, count, null);
        count = n;
    }

    private static void room(int n) {
        if (sections.length >= n) return;
        int size = Math.max(n + n / 2, 4096);
        sections = Arrays.copyOf(sections, size);
        x = Arrays.copyOf(x, size);
        y = Arrays.copyOf(y, size);
        z = Arrays.copyOf(z, size);
        depth = new float[size];
    }

    private static void put(int i, Object node) {
        RenderSection s = ((NodePickAccess) node).antimatter$section();
        BlockPos p = s.getOrigin();
        sections[i] = s;
        x[i] = p.getX() - baseX;
        y[i] = p.getY() - baseY;
        z[i] = p.getZ() - baseZ;
    }

    private static final float[] P = new float[24];

    /** The nearest of the six planes for every section: positive inside, by how many blocks. */
    private static void measure(Frustum frustum) {
        FrustumPickAccess f = (FrustumPickAccess) frustum;
        Matrix4f m = f.antimatter$matrix();
        double dx = baseX - f.antimatter$camX(), dy = baseY - f.antimatter$camY(), dz = baseZ - f.antimatter$camZ();
        plane(0, m.m03() + m.m00(), m.m13() + m.m10(), m.m23() + m.m20(), m.m33() + m.m30(), dx, dy, dz);
        plane(4, m.m03() - m.m00(), m.m13() - m.m10(), m.m23() - m.m20(), m.m33() - m.m30(), dx, dy, dz);
        plane(8, m.m03() + m.m01(), m.m13() + m.m11(), m.m23() + m.m21(), m.m33() + m.m31(), dx, dy, dz);
        plane(12, m.m03() - m.m01(), m.m13() - m.m11(), m.m23() - m.m21(), m.m33() - m.m31(), dx, dy, dz);
        plane(16, m.m03() + m.m02(), m.m13() + m.m12(), m.m23() + m.m22(), m.m33() + m.m32(), dx, dy, dz);
        plane(20, m.m03() - m.m02(), m.m13() - m.m12(), m.m23() - m.m22(), m.m33() - m.m32(), dx, dy, dz);
        float[] d = depth;
        first(d, x, y, z, count, P[0], P[1], P[2], P[3]);
        for (int k = 4; k < 24; k += 4) nearer(d, x, y, z, count, P[k], P[k + 1], P[k + 2], P[k + 3]);
    }

    private static void plane(int at, float a, float b, float c, float w, double dx, double dy, double dz) {
        double l = Math.sqrt((double) a * a + (double) b * b + (double) c * c);
        double na = a / l, nb = b / l, nc = c / l;
        P[at] = (float) na;
        P[at + 1] = (float) nb;
        P[at + 2] = (float) nc;
        P[at + 3] = (float) (w / l + na * dx + nb * dy + nc * dz + 16 * (Math.max(na, 0) + Math.max(nb, 0) + Math.max(nc, 0)));
    }

    // Two small loops without branches: the compiler turns them into vector code.
    private static void first(float[] d, float[] x, float[] y, float[] z, int n, float a, float b, float c, float e) {
        for (int i = 0; i < n; i++) d[i] = a * x[i] + b * y[i] + c * z[i] + e;
    }

    private static void nearer(float[] d, float[] x, float[] y, float[] z, int n, float a, float b, float c, float e) {
        for (int i = 0; i < n; i++) d[i] = Math.min(d[i], a * x[i] + b * y[i] + c * z[i] + e);
    }

    private static boolean verify(LinkedHashSet<?> nodes, Frustum frustum) {
        int i = 0;
        List<String> wrong = new ArrayList<>();
        for (Object o : nodes) {
            RenderSection s = ((NodePickAccess) o).antimatter$section();
            float v = depth[i];
            if (s != sections[i] || (v > EDGE || v >= -EDGE && frustum.isVisible(s.getBoundingBox())) != frustum.isVisible(s.getBoundingBox())) wrong.add(s.getOrigin() + " " + v);
            i++;
        }
        if (wrong.isEmpty() && i == count) return true;
        Guard.disable(Feature.SECTION_PICK, "another answer than vanilla's for " + wrong.size() + " of " + count + " sections" + (wrong.isEmpty() ? "" : ", first " + wrong.get(0)));
        return false;
    }

    private static boolean ready() {
        if (ready < 0) return false;
        String why = ForeignPatches.touching("net/minecraft/client/renderer/culling/Frustum", "isVisible");
        if (why == null) why = ForeignPatches.touching("net/minecraft/client/renderer/culling/Frustum", "cubeInFrustum");
        if (why == null) why = ForeignPatches.touching("net/minecraft/client/renderer/SectionOcclusionGraph", "addSectionsInFrustum");
        ready = why == null ? 1 : -1;
        if (why != null) Guard.disable(Feature.SECTION_PICK, "another mod changes the view test (" + why + ")");
        return why == null;
    }
}
