package ee.vance.antimatter.modern;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Which blocks of a section nobody can look through, one bit each, written down by the thread that builds its mesh and
 * kept with that mesh: what the picture shows and what counts as a wall can never differ. A block counts when it is a
 * full cube for the game and its model really covers all six sides with the opaque layer (a resource pack can make
 * stone see-through).
 */
public final class Solid {
    private static final byte NO = 1, YES = 2;
    public static final long[] FULL = new long[64];
    private static volatile BlockStateModelSet models;

    static {
        Arrays.fill(FULL, -1L);
    }

    private Solid() {
    }

    /** A builder was made: with new models everything known about blocks is out of date. */
    public static synchronized void models(BlockStateModelSet set) {
        if (set == models) return;
        models = set;
        for (BlockState s : Block.BLOCK_STATE_REGISTRY) s.antimatter$wall = 0;
    }

    /** Bit {@code y << 8 | z << 4 | x}, or null: no such block. */
    public static long[] of(SectionPos at, RenderSectionRegion region, BlockStateModelSet set) {
        if (!Feature.ENTITY_CULL.on()) return null;
        int x0 = at.minBlockX(), y0 = at.minBlockY(), z0 = at.minBlockZ(), count = 0;
        long[] bits = null;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                long row = 0;
                for (int x = 0; x < 16; x++) if (wall(region.getBlockState(p.set(x0 + x, y0 + y, z0 + z)), set)) row |= 1L << x;
                if (row == 0) continue;
                if (bits == null) bits = new long[64];
                bits[y << 2 | z >> 2] |= row << ((z & 3) << 4);
                count += Long.bitCount(row);
            }
        }
        return count == 4096 ? FULL : bits;
    }

    static boolean has(long[] bits, int x, int y, int z) {
        return bits != null && (bits[(y & 15) << 2 | (z & 15) >> 2] >>> ((z & 3) << 4 | x & 15) & 1) != 0;
    }

    /** With the models that count now. */
    public static boolean wall(BlockState s) {
        BlockStateModelSet set = models;
        return set != null && wall(s, set);
    }

    private static boolean wall(BlockState s, BlockStateModelSet set) {
        byte k = s.antimatter$wall;
        if (k == 0) {
            k = look(s, set) ? YES : NO;
            s.antimatter$wall = k;
            if (set != models) s.antimatter$wall = 0;
        }
        return k == YES;
    }

    private static boolean look(BlockState s, BlockStateModelSet set) {
        if (!s.isSolidRender() || s.getRenderShape() != RenderShape.MODEL) return false;
        BlockStateModel model = set.get(s);
        RandomSource random = RandomSource.create(0);
        List<BlockStateModelPart> parts = new ArrayList<>();
        for (int i = 0; i < 64; i++) { // models may differ from place to place
            parts.clear();
            random.setSeed(i * 0x9E3779B97F4A7C15L);
            model.collectParts(random, parts);
            for (Direction d : Direction.values()) if (!covered(parts, d)) return false;
        }
        return true;
    }

    private static boolean covered(List<BlockStateModelPart> parts, Direction d) {
        for (BlockStateModelPart part : parts) for (BakedQuad q : part.getQuads(d)) if (q.materialInfo().layer() == ChunkSectionLayer.SOLID && whole(q, d)) return true;
        return false;
    }

    /** The four corners of the quad are the four corners of the block's side. */
    private static boolean whole(BakedQuad q, Direction d) {
        int seen = 0, axis = d.getAxis().ordinal();
        for (int i = 0; i < 4; i++) {
            var p = q.position(i);
            float u = p.get((axis + 1) % 3), v = p.get((axis + 2) % 3);
            if (Math.abs(p.get(axis) - (d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0)) > 1.0E-4F || !end(u) || !end(v)) return false;
            seen |= 1 << (u > 0.5F ? 1 : 0) + (v > 0.5F ? 2 : 0);
        }
        return seen == 15;
    }

    private static boolean end(float f) {
        return Math.abs(f) < 1.0E-4F || Math.abs(f - 1) < 1.0E-4F;
    }
}
