package rip.antimatter.cull;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.world.World;
import net.minecraft.client.renderer.chunk.ChunkCompileTaskGenerator;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.util.EnumWorldBlockLayer;
import net.minecraft.util.BlockPos;

/** A block can cover a sight line only if its full cube is in a currently visible solid mesh.
 * Recheck each section on its first use per pass, including the ring-buffer coordinates. */
final class DrawnBlocks implements SlabProof.Blocks {
    private World world;
    private RenderGlobal renderer;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    // These hints refer to list indices only. They never retain a chunk between passes.
    private final int[] hints = new int[16384];
    private int indexed;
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
        indexed = 0;
    }

    void end() {
        world = null;
        renderer = null;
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
        pos.set(x, y, z);
        if (!world.isBlockLoaded(pos)) return false;
        net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
        return state.getBlock().isOpaqueCube() && state.getBlock().isFullCube();
    }

    private boolean current(int x, int y, int z) {
        if (renderer.viewFrustum == null || renderer.renderInfos == null) return false;
        pos.set(x << 4, y << 4, z << 4);
        RenderChunk c = renderer.viewFrustum.getRenderChunk(pos);
        if (c == null || !c.getPosition().equals(pos) || c.needsUpdate
                || c.compiledChunk.isLayerEmpty(EnumWorldBlockLayer.SOLID)) return false;
        ChunkCompileTaskGenerator task = c.compileTask;
        if (task != null && task.getStatus() != ChunkCompileTaskGenerator.Status.DONE) return false;
        int slot = c.index & (hints.length - 1);
        int at = hints[slot], n = renderer.renderInfos.size();
        if (at < n && renderer.renderInfos.get(at).renderChunk == c) return true;
        while (indexed < n) {
            RenderChunk seen = renderer.renderInfos.get(indexed).renderChunk;
            hints[seen.index & (hints.length - 1)] = indexed++;
            if (seen == c) return true;
        }
        return false;
    }
}
