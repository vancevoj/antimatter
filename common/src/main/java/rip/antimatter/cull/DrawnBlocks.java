package rip.antimatter.cull;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.world.World;
import rip.antimatter.land.Land;
import rip.antimatter.mesher.Builds;
import rip.antimatter.terrain.SectionGraph;
import net.minecraft.client.renderer.WorldRenderer;

/** A block can cover a sight line only if its full cube is in a currently visible solid mesh.
 * Recheck each section on its first use per pass, including the ring-buffer coordinates. */
final class DrawnBlocks implements SlabProof.Blocks {
    private World world;
    private RenderGlobal renderer;
    private WorldRenderer[] sections;
    private int width;
    private int pass, lastX, lastY, lastZ;
    private boolean last, known;
    private final int[] blockPass = new int[4096];
    private final long[] blockKeys = new long[4096];
    private final boolean[] opaque = new boolean[4096];

    void begin(Minecraft mc) {
        world = mc.theWorld;
        renderer = mc.renderGlobal;
        known = false;
        if (++pass == 0) {
            java.util.Arrays.fill(blockPass, 0);
            pass++;
        }
        sections = ((Land.Sections)renderer).am$sections();
        width = sections == null ? 0 : (int)Math.sqrt(sections.length / 16);
        if (width != 0 && width * width * 16 != sections.length) width = 0;
    }

    void end() {
        world = null;
        renderer = null;
        sections = null;
    }

    @Override public boolean solid(int x, int y, int z) {
        if (y < 0 || y >= 256) return false;
        long key = ((long)x << 34) | ((z & 0x3ffffffL) << 8) | y;
        int slot = (x * 73856093 ^ y * 19349663 ^ z * 83492791) & (blockPass.length - 1);
        if (blockPass[slot] == pass && blockKeys[slot] == key) return opaque[slot];
        boolean full = cube(x, y, z);
        blockPass[slot] = pass;
        blockKeys[slot] = key;
        return opaque[slot] = full;
    }

    @Override public boolean solidAndDrawn(int x, int y, int z) {
        if (!solid(x, y, z)) return false;
        int a = x >> 4, b = y >> 4, c = z >> 4;
        if (!known || lastX != a || lastY != b || lastZ != c) {
            last = current(a, b, c);
            lastX = a;
            lastY = b;
            lastZ = c;
            known = true;
        }
        return last;
    }

    private boolean cube(int x, int y, int z) {
        if (!world.blockExists(x, y, z)) return false;
        net.minecraft.block.Block block = world.getBlock(x, y, z);
        return block.isOpaqueCube() && block.renderAsNormalBlock() && block.getLightOpacity() == 255;
    }

    private boolean current(int x, int y, int z) {
        if (width == 0) return false;
        WorldRenderer c = sections[(Math.floorMod(z, width) * 16 + y) * width + Math.floorMod(x, width)];
        return c != null && c.posX == x * 16 && c.posY == y * 16 && c.posZ == z * 16
                && c.isInFrustum && c.isVisible && !c.skipRenderPass[0] && !c.needsUpdate
                && !Builds.pending(c) && SectionGraph.drawn(c);
    }
}
