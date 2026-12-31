package ee.vance.antimatter.oled;

import ee.vance.antimatter.mixin.oledthings.LevelRendererSkyAccess;
import ee.vance.antimatter.mixin.oledthings.ViewAreaSkyAccess;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Per-frame visibility shared by the OLED parts (render thread): can any sight line reach a box this frame?
 *
 * <p>Two proofs, used in this order; without either the answer is "maybe" and the caller draws:
 * <ol>
 *   <li>The camera is sealed ({@link SkyReach} closed its flood fill): a box can be seen only through the open blocks
 *   the fill reached, so a box that touches none of them is hidden. Exact on the meshes drawn this frame.</li>
 *   <li>Vanilla's own terrain list: a box none of whose sections are in this frame's drawn section list sits where
 *   the occlusion graph found no way in (the rule {@code render.entityCull} uses: "it draws where its terrain
 *   draws"). Used only on frames where that list is current: no mesh published after the graph update, no graph
 *   rebuild pending, because a mesh that opened a hole this frame is not in the list until the next update.</li>
 * </ol>
 */
public final class OledView {
    /** Meshes published (any section), counted by the rebuild task hook. */
    public static final AtomicLong PUBLISHED = new AtomicLong();
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();

    private static int pass;
    private static long publishedAtSetup;
    private static boolean graphStable;
    private static int stampedPass = -1;
    private static boolean stampUsable;
    private static int[] stamp = new int[0];
    private static ViewArea area;
    /** The mark the last walk wrote into {@link #stamp}, and the list it walked (a still camera walks it once). */
    private static int mark;
    private static long markedList = Long.MIN_VALUE;
    private static ViewArea markedArea;

    private OledView() {
    }

    /** Right after vanilla's setupRender: the drawn list for this frame is made. */
    public static void afterSetup(LevelRenderer lr) {
        pass++;
        publishedAtSetup = PUBLISHED.get();
        try {
            var g = ((LevelRendererSkyAccess) lr).antimatter$oledGraph();
            graphStable = g != null && !SkyReach.unstable(g);
        } catch (Throwable t) {
            graphStable = false;
        }
    }

    /** The drawn-list proof is usable this frame (see class note). */
    private static boolean listCurrent() {
        if (stampedPass != pass) {
            stampedPass = pass;
            stampUsable = false;
            if (!graphStable || !Minecraft.getInstance().smartCull) {
                return false;
            }
            LevelRenderer lr = Minecraft.getInstance().levelRenderer;
            var acc = (LevelRendererSkyAccess) lr;
            ViewArea va = acc.antimatter$oledViewArea();
            ObjectArrayList<RenderSection> vis = acc.antimatter$oledVisible();
            if (va == null || va.sections == null || vis == null || vis.isEmpty()) {
                return false;
            }
            area = va;
            stampUsable = true;
            long list = ee.vance.antimatter.frame.VisibleSections.stamp(vis);
            if (list == markedList && va == markedArea && stamp.length >= va.sections.length) {
                return PUBLISHED.get() == publishedAtSetup; // the same sections as the last walk
            }
            markedList = list;
            markedArea = va;
            if (stamp.length < va.sections.length) {
                stamp = new int[va.sections.length];
            }
            Object[] a = vis.elements();
            int ps = ++mark;
            for (int i = 0, n = vis.size(); i < n; i++) {
                int idx = ((RenderSection) a[i]).index;
                if (idx >= 0 && idx < stamp.length) {
                    stamp[idx] = ps;
                }
            }
        }
        return stampUsable && PUBLISHED.get() == publishedAtSetup;
    }

    /**
     * True only with a proof that no sight line reaches any point of the box this frame (world coordinates).
     * {@code maxBlocks} bounds the block test of the sealed proof (larger boxes fall back to the section test).
     */
    public static boolean hidden(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, int maxBlocks) {
        if (Double.isNaN(minX + minY + minZ + maxX + maxY + maxZ)) {
            return false;
        }
        int x0 = Mth.floor(minX);
        int y0 = Mth.floor(minY);
        int z0 = Mth.floor(minZ);
        int x1 = Mth.floor(maxX);
        int y1 = Mth.floor(maxY);
        int z1 = Mth.floor(maxZ);
        if (OledSky.sealedThisFrame()) {
            if (!OledSky.anyReachedSection(x0 >> 4, y0 >> 4, z0 >> 4, x1 >> 4, y1 >> 4, z1 >> 4)) {
                return true; // no open block in any section the box touches
            }
            long n = (long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1);
            if (n <= maxBlocks) {
                for (int x = x0; x <= x1; x++) {
                    for (int y = y0; y <= y1; y++) {
                        for (int z = z0; z <= z1; z++) {
                            if (OledSky.openBlock(x, y, z)) {
                                return false;
                            }
                        }
                    }
                }
                return true;
            }
        }
        if (!listCurrent()) {
            return false;
        }
        int sx0 = x0 >> 4;
        int sy0 = y0 >> 4;
        int sz0 = z0 >> 4;
        int sx1 = x1 >> 4;
        int sy1 = y1 >> 4;
        int sz1 = z1 >> 4;
        if ((long) (sx1 - sx0 + 1) * (sy1 - sy0 + 1) * (sz1 - sz0 + 1) > 64) {
            return false;
        }
        if (sx0 == sx1 && sy0 == sy1 && sz0 == sz1) {
            // most particles: one section, and the ones next in the list usually share it
            if (sx0 == lastSx && sy0 == lastSy && sz0 == lastSz && lastPass == pass) {
                return lastHidden;
            }
            boolean h = sectionHidden(sx0, sy0, sz0);
            lastSx = sx0;
            lastSy = sy0;
            lastSz = sz0;
            lastPass = pass;
            lastHidden = h;
            return h;
        }
        for (int sx = sx0; sx <= sx1; sx++) {
            for (int sy = sy0; sy <= sy1; sy++) {
                for (int sz = sz0; sz <= sz1; sz++) {
                    if (!sectionHidden(sx, sy, sz)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static int lastSx;
    private static int lastSy;
    private static int lastSz;
    private static int lastPass = -1;
    private static boolean lastHidden;

    /** No terrain of this section is drawn this frame (the graph found no way in); false when unsure. */
    private static boolean sectionHidden(int sx, int sy, int sz) {
        RenderSection rs = ((ViewAreaSkyAccess) area).antimatter$oledSectionAt(POS.set(sx << 4, sy << 4, sz << 4));
        if (rs == null) {
            return false; // above or below the world: vanilla decides
        }
        BlockPos o = rs.getOrigin();
        if (o.getX() != sx << 4 || o.getY() != sy << 4 || o.getZ() != sz << 4) {
            return false; // beyond the grid
        }
        return !(rs.index < stamp.length && stamp[rs.index] == mark);
    }
}
