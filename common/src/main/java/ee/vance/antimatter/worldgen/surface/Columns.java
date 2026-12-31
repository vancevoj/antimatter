package ee.vance.antimatter.worldgen.surface;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseColumn;

import java.util.BitSet;
import java.util.Locale;
import java.util.concurrent.atomic.LongAdder;

/**
 * Fills the columns of a new chunk with what the rules give (ChunkTerrainBuilder.fillColumn), in the game's order from the
 * top down: the same blocks, palettes, counters and marks. A stretch without caves is written in one go.
 */
public final class Columns {
    private static final LongAdder COLUMNS = new LongAdder(), BLOCKS = new LongAdder(), QUESTIONS = new LongAdder();
    private final Rules rules;
    private final ChunkAccess chunk;
    private final Sections sections;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final int minY, maxY;

    public Columns(Rules rules, ChunkAccess chunk) {
        this.rules = rules;
        this.chunk = chunk;
        this.sections = new Sections(chunk);
        LevelHeightAccessor h = chunk.getHeightAccessorForGeneration();
        minY = h.getMinY();
        maxY = h.getMaxY();
    }

    public void fill(NoiseColumn column, int x, int z, CarvingMask mask, Aquifer aquifer) {
        BlockState[] blocks = column.blocks;
        int bottom = column.minBlockY(), lx = x & 15, lz = z & 15, above = 0, water = Integer.MIN_VALUE;
        BitSet caves = mask == null ? null : mask.mask;
        int caveBase = mask == null ? 0 : mask.getIndexXz(lx, lz), caveMin = mask == null ? 0 : mask.minY(), caveTop = mask == null ? -1 : mask.maxY() - caveMin;
        int solid = 0, asked = 0;
        boolean opened = false; // caves took the top of this ground away
        rules.column(x, z, column.surfaceGradientX(), column.surfaceGradientZ());
        pos.set(x, 0, z);
        int i = column.topIndexY();
        while (i >= 0) {
            BlockState here = blocks[i];
            int y = i + bottom;
            if (here != NoiseColumn.SOLID) {
                if (here == NoiseColumn.AIR) {
                    above = 0;
                    water = Integer.MIN_VALUE;
                } else {
                    if (water == Integer.MIN_VALUE) water = y + 1;
                    if (y >= minY && y <= maxY) {
                        // water down to the next other block
                        int to = i;
                        while (to > 0 && blocks[to - 1] == here && to - 1 + bottom >= minY) to--;
                        sections.write(lx, lz, to + bottom, y, here);
                        for (int k = i; k >= to; k--) {
                            if (column.fluidUpdates.get(k)) chunk.markPosForPostProcessing(pos.setY(k + bottom));
                            if (opened) opened = cave(caves, caveBase, caveMin, caveTop, k + bottom);
                        }
                        i = to - 1;
                        continue;
                    }
                }
                if (opened) opened = cave(caves, caveBase, caveMin, caveTop, y);
                i--;
                continue;
            }
            int end = i;
            while (end > 0 && blocks[end - 1] == NoiseColumn.SOLID) end--;
            int ceiling = end == 0 ? DimensionType.WAY_BELOW_MIN_Y : end, floor = Math.max(end + bottom, minY);
            if (y > maxY) { // above what is made here: only counted
                int skip = Math.min(y - maxY, i - end + 1);
                above += skip;
                i -= skip;
                continue;
            }
            int known = Integer.MAX_VALUE; // the answer holds down to here
            BlockState state = null;
            for (; y >= floor; y--) {
                above++;
                solid++;
                int below = y - bottom - ceiling + 1;
                if (y < known) {
                    state = rules.ask(y, above, below, water, floor);
                    asked++;
                    known = Math.max(rules.low, floor);
                }
                int cave = nextCave(caves, caveBase, caveMin, caveTop, y);
                if (cave < y && !opened) {
                    int to = Math.max(known, cave + 1);
                    if (state != null) {
                        sections.write(lx, lz, to, y, state);
                        if (!state.getFluidState().isEmpty()) for (int k = y; k >= to; k--) chunk.markPosForPostProcessing(pos.setY(k));
                    }
                    above += y - to;
                    solid += y - to;
                    y = to;
                    continue;
                }
                BlockState block = state;
                if (cave == y && (block == null || !block.is(BlockTags.UNCARVABLE))) {
                    BlockState instead = ee.vance.antimatter.worldgen.AquiferFast.block(aquifer, x, y, z, 0.0);
                    if (instead != NoiseColumn.SOLID) {
                        opened |= above == 1;
                        if (instead != NoiseColumn.AIR) {
                            sections.write(lx, lz, y, y, instead);
                            if (aquifer.shouldScheduleFluidUpdate()) chunk.markPosForPostProcessing(pos.setY(y));
                        }
                        continue;
                    }
                }
                if (opened) {
                    if (block != null && block.is(Blocks.DIRT)) block = rules.ask(y, 1, below, water, floor);
                    opened = false;
                }
                if (block != null) {
                    sections.write(lx, lz, y, y, block);
                    if (!block.getFluidState().isEmpty()) chunk.markPosForPostProcessing(pos.setY(y));
                }
            }
            above += y - (end + bottom) + 1; // solid blocks below what is made here
            i = end - 1;
        }
        COLUMNS.increment();
        BLOCKS.add(solid);
        QUESTIONS.add(asked);
    }

    public static String stats() {
        long n = Math.max(1, COLUMNS.sum());
        return String.format(Locale.ROOT, "Surface of new land: %d columns, %.1f solid blocks and %.1f questions per column", COLUMNS.sum(), (double) BLOCKS.sum() / n, (double) QUESTIONS.sum() / n);
    }

    private static boolean cave(BitSet caves, int base, int min, int top, int y) {
        int k = y - min;
        return k >= 0 && k <= top && caves.get(base + k);
    }

    /** The highest cave block at or below y, MIN_VALUE without one. */
    private static int nextCave(BitSet caves, int base, int min, int top, int y) {
        int k = Math.min(y - min, top);
        if (k < 0) return Integer.MIN_VALUE;
        int at = caves.previousSetBit(base + k);
        return at < base ? Integer.MIN_VALUE : at - base + min;
    }
}
