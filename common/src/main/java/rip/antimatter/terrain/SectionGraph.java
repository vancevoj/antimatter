package rip.antimatter.terrain;

import rip.antimatter.core.Feature;
import java.util.Arrays;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;

/** An extra visibility check for buffered sections. Leave the game's frustum and list order
 * intact. A straight ray can only cross section planes away from the eye. Keep every incoming
 * side at each distance, including paths that arrive after the first one. */
public final class SectionGraph {
    private static final OpenSides SIDES = new OpenSides();
    private static WorldRenderer[] cells = new WorldRenderer[0];
    private static long[] links = new long[0];
    private static int[] queue = new int[0];
    private static byte[] entered = new byte[0];
    private static int width, plane, building = -1, reads, eyeX, eyeY, eyeZ;
    private static boolean valid, active;
    private static long searches, skipped;

    private SectionGraph() { }

    static void reset(WorldRenderer[] sections) {
        int n = sections == null || !Feature.WALK.on() ? 0 : sections.length;
        width = (int)Math.sqrt(n / 16);
        if (width * width * 16 != n) width = n = 0;
        plane = width * 16;
        cells = new WorldRenderer[n];
        links = new long[n];
        queue = new int[n];
        entered = new byte[n];
        Arrays.fill(links, Walk.OPEN);
        valid = active = false;
        building = -1;
        if (n == 0) return;
        // chunkIndex counts z first, unlike the array in RenderGlobal.
        for (WorldRenderer w : sections) {
            int i = w.chunkIndex;
            if (i < 0 || i >= n || cells[i] != null || index(w.posX >> 4, w.posY >> 4, w.posZ >> 4) != i) {
                reset(null);
                return;
            }
            cells[i] = w;
        }
    }

    private static int index(int x, int y, int z) {
        return Math.floorMod(x, width) * plane + y * width + Math.floorMod(z, width);
    }

    public static void moved(int i) {
        if (i < 0 || i >= links.length) return;
        links[i] = Walk.OPEN;
        valid = active = false;
    }

    public static void begin(WorldRenderer w) {
        int i = w.chunkIndex;
        building = -1;
        if (!w.needsUpdate || i < 0 || i >= links.length || cells[i] != w) return;
        building = i;
        reads = 0;
        SIDES.clear();
    }

    public static void block(Block block, int x, int y, int z) {
        if (building < 0 || reads >= 4096) return;
        reads++;
        if (block.isOpaqueCube() && block.renderAsNormalBlock() && block.getRenderType() == 0
                && block.getLightOpacity() == 255) SIDES.solid(x, y, z);
    }

    public static void finish() {
        if (building < 0) return;
        install(building, reads == 4096 ? SIDES.links() : Walk.OPEN);
        building = -1;
    }

    static void install(int slot, long mask) {
        if (slot >= 0 && slot < links.length && links[slot] != mask) {
            links[slot] = mask;
            valid = active = false;
        }
    }

    private static int visit(int i, int x, int y, int z, int side, int end) {
        WorldRenderer w = cells[i];
        if (w.posX != x * 16 || w.posY != y * 16 || w.posZ != z * 16) return end;
        if (entered[i] == 0) queue[end++] = i;
        entered[i] |= 1 << side;
        return end;
    }

    /** Once per change of connectivity or camera section, independent of looking direction. */
    static void view(double x, double y, double z) {
        active = false;
        if (width == 0 || !Feature.WALK.on() || !(y >= 0 && y < 256)
                || !Double.isFinite(x) || !Double.isFinite(z)) return;
        // An offset camera can see fogged background faces through seams beside water.
        // Keep the original list for those views and for the two stereo passes.
        GameSettings options = Minecraft.getMinecraft().gameSettings;
        if (options.thirdPersonView != 0 || options.debugCamEnable || options.anaglyph) return;
        int cx = (int)Math.floor(x) >> 4, cy = (int)y >> 4, cz = (int)Math.floor(z) >> 4;
        if (valid && eyeX == cx && eyeY == cy && eyeZ == cz) {
            active = true;
            return;
        }
        valid = false;
        Arrays.fill(entered, (byte)0);
        int end = visit(index(cx, cy, cz), cx, cy, cz, 0, 0);
        if (end == 0) return;
        boolean fast = Feature.SECTION_PICK.on();
        for (int head = 0; head < end; head++) {
            int i = queue[head];
            WorldRenderer w = cells[i];
            int a = w.posX >> 4, b = w.posY >> 4, c = w.posZ >> 4;
            int dx = a - cx, dy = b - cy, dz = c - cz;
            int out = 63;
            if (links[i] != Walk.OPEN && (Math.abs(dx) > 1 || Math.abs(dy) > 1 || Math.abs(dz) > 1)) {
                out = 0;
                if (fast) {
                    long edges=links[i];
                    int mask=entered[i];
                    if ((mask&1)!=0) out|=(int)edges;
                    if ((mask&2)!=0) out|=(int)(edges>>>6);
                    if ((mask&4)!=0) out|=(int)(edges>>>12);
                    if ((mask&8)!=0) out|=(int)(edges>>>18);
                    if ((mask&16)!=0) out|=(int)(edges>>>24);
                    if ((mask&32)!=0) out|=(int)(edges>>>30);
                    out&=63;
                } else for (int in=entered[i];in!=0;in&=in-1)
                    out|=(int)(links[i]>>>(6*Integer.numberOfTrailingZeros(in)))&63;
            }
            if (dy <= 0 && b > 0 && (out & 1) != 0) end = visit(i - width, a, b - 1, c, 1, end);
            if (dy >= 0 && b < 15 && (out & 2) != 0) end = visit(i + width, a, b + 1, c, 0, end);
            if (dz <= 0 && (out & 4) != 0) end = visit(i % width == 0 ? i + width - 1 : i - 1, a, b, c - 1, 3, end);
            if (dz >= 0 && (out & 8) != 0) end = visit(i % width == width - 1 ? i - width + 1 : i + 1, a, b, c + 1, 2, end);
            if (dx <= 0 && (out & 16) != 0) end = visit(i < plane ? i + cells.length - plane : i - plane, a - 1, b, c, 5, end);
            if (dx >= 0 && (out & 32) != 0) end = visit(i >= cells.length - plane ? i + plane - cells.length : i + plane, a + 1, b, c, 4, end);
        }
        searches++;
        eyeX = cx;
        eyeY = cy;
        eyeZ = cz;
        valid = active = true;
    }

    public static boolean drawn(WorldRenderer section) {
        int i = section.chunkIndex;
        return !active || (i >= 0 && i < entered.length && cells[i] == section && entered[i] != 0);
    }

    static boolean hidden(int slot) {
        if (!active || entered[slot / 3] != 0) return false;
        skipped++;
        return true;
    }

    public static String stats() { return searches + " searches, " + skipped + " hidden section draws"; }
}
