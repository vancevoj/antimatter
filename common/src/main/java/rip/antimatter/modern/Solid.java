package rip.antimatter.modern;

import rip.antimatter.core.Feature;
import rip.antimatter.platform.Layers;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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
    /** One of the models of now: with new resource packs all of them are others. */
    private static volatile BlockStateModel models;

    static {
        Arrays.fill(FULL, -1L);
    }

    private Solid() {
    }

    /** With new models everything known about blocks is out of date. */
    private static synchronized void models(BlockStateModel set) {
        if (set == models) return;
        models = set;
        for (BlockState s : Block.BLOCK_STATE_REGISTRY) s.antimatter$wall = 0;
    }

    /** Bit {@code y << 8 | z << 4 | x}, or null: no such block. */
    public static long[] of(SectionPos at, RenderSectionRegion region, BlockRenderDispatcher blocks) {
        if (!Feature.ENTITY_CULL.on() && !Feature.TERRAIN_OCCLUSION.on()) return null;
        BlockStateModel now = blocks.getBlockModel(Blocks.STONE.defaultBlockState());
        if (now != models) models(now);
        int x0 = at.minBlockX(), y0 = at.minBlockY(), z0 = at.minBlockZ(), count = 0;
        long[] bits = null;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                long row = 0;
                for (int x = 0; x < 16; x++) if (wall(region.getBlockState(p.set(x0 + x, y0 + y, z0 + z)), blocks, now)) row |= 1L << x;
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

    /** Whether all blocks of a piece of layer {@code i} across axis {@code a} are there, rows of 16 at once: along the next axis from p0 to p1, along the one after it from q0 to q1. */
    static boolean filled(long[] bits, int a, int i, int p0, int p1, int q0, int q1) {
        if (a == 0) { // y, z
            for (int y = p0; y <= p1; y++) for (int z = q0; z <= q1; ) {
                int to = Math.min(q1, z | 3);
                long m = 0;
                for (int k = z; k <= to; k++) m |= 1L << ((k & 3) << 4 | i);
                if ((bits[y << 2 | z >> 2] & m) != m) return false;
                z = to + 1;
            }
        } else if (a == 1) { // z, x
            long row = (1L << q1 - q0 + 1) - 1 << q0;
            for (int z = p0; z <= p1; z++) if ((bits[i << 2 | z >> 2] >>> ((z & 3) << 4) & row) != row) return false;
        } else { // x, y
            long row = (1L << p1 - p0 + 1) - 1 << p0;
            for (int y = q0; y <= q1; y++) if ((bits[y << 2 | i >> 2] >>> ((i & 3) << 4) & row) != row) return false;
        }
        return true;
    }

    private static boolean wall(BlockState s, BlockRenderDispatcher blocks, BlockStateModel now) {
        byte k = s.antimatter$wall;
        if (k == 0) {
            k = look(s, blocks) ? YES : NO;
            s.antimatter$wall = k;
            if (now != models) s.antimatter$wall = 0;
        }
        return k == YES;
    }

    private static boolean look(BlockState s, BlockRenderDispatcher blocks) {
        if (!s.isSolidRender() || s.getRenderShape() != RenderShape.MODEL) return false;
        BlockStateModel model = blocks.getBlockModel(s);
        RandomSource random = RandomSource.create(0);
        List<BlockModelPart> parts = new ArrayList<>();
        for (int i = 0; i < 64; i++) { // models may differ from place to place
            parts.clear();
            random.setSeed(i * 0x9E3779B97F4A7C15L);
            model.collectParts(random, parts);
            for (Direction d : Direction.values()) if (!covered(parts, d, s)) return false;
        }
        return true;
    }

    private static boolean covered(List<BlockModelPart> parts, Direction d, BlockState s) {
        for (BlockModelPart part : parts) if (Layers.of(part, s) == ChunkSectionLayer.SOLID) for (BakedQuad q : part.getQuads(d)) if (whole(q, d)) return true;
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
