package ee.vance.antimatter.light;

import ee.vance.antimatter.mixin.lightengine.EngineAccess;
import ee.vance.antimatter.mixin.lightengine.SkyStorageAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import net.minecraft.world.level.chunk.LightChunk;
import net.minecraft.world.level.lighting.LightEngine.QueueEntry;

/**
 * Sky light (light.engine.sky): vanilla's SkyLightEngine rules ported one by one (column sources from the chunk's
 * ChunkSkyLightSources, removing and adding sources in a column, the decrease and increase rules, and light passing
 * down beside sections without light data), in vanilla's order through vanilla's queues, on the run's section table.
 * Every value read and written and every queue entry is the one vanilla makes (LightProof compares every sky section).
 */
final class SkyLightRun extends LightRun {
    private static final long PULL_LIGHT_IN_ENTRY = QueueEntry.decreaseAllDirections(1);
    private static final long REMOVE_TOP_SKY_SOURCE_ENTRY = QueueEntry.decreaseAllDirections(15);
    private static final long REMOVE_SKY_SOURCE_ENTRY = QueueEntry.decreaseSkipOneDirection(15, Direction.UP);
    private static final long ADD_SKY_SOURCE_ENTRY = QueueEntry.increaseSkipOneDirection(15, false, Direction.UP);

    private final SkyStorageAccess sky;
    /** Vanilla's currentLowestY of the updating map: fixed during a run (it changes only when sections are added). */
    private int lowest;

    SkyLightRun(EngineAccess engine) {
        super(engine);
        this.sky = (SkyStorageAccess) engine.antimatter$storage();
    }

    @Override
    public boolean active() {
        return LightEngines.skyActive();
    }

    @Override
    public void fail(Throwable t) {
        LightEngines.fail(ee.vance.antimatter.core.Feature.LIGHT_ENGINE_SKY, t);
    }

    @Override
    public boolean propagateSources(ChunkPos pos, ChunkSkyLightSources empty) {
        try {
            this.sources(pos, empty);
            return true;
        } catch (Throwable t) {
            this.fail(t);
            return false;
        }
    }

    private ChunkSkyLightSources sourcesOf(int cx, int cz, ChunkSkyLightSources empty) {
        LightChunk c = this.chunks.getChunkForLighting(cx, cz);
        return c != null ? c.getSkyLightSources() : empty;
    }

    /**
     * Vanilla's SkyLightEngine.propagateLightSources: from the top section down, every block at or above its column's
     * lowest sky source gets 15, and the queue gets the source entries vanilla makes (the lowest source of each column,
     * and the blocks a neighbouring column's sources leave open to the side), column by column in vanilla's order. A
     * layer that is all 15 without stored data takes its data once (vanilla's first write does that) and then needs no
     * per-block writes: every one of them would write 15 over 15.
     */
    private void sources(ChunkPos pos, ChunkSkyLightSources empty) {
        long column = SectionPos.getZeroNode(pos.x(), pos.z());
        this.storage.antimatter$setLightEnabled(column, true);
        ChunkSkyLightSources c = this.sourcesOf(pos.x(), pos.z(), empty);
        ChunkSkyLightSources north = this.sourcesOf(pos.x(), pos.z() - 1, empty);
        ChunkSkyLightSources south = this.sourcesOf(pos.x(), pos.z() + 1, empty);
        ChunkSkyLightSources west = this.sourcesOf(pos.x() - 1, pos.z(), empty);
        ChunkSkyLightSources east = this.sourcesOf(pos.x() + 1, pos.z(), empty);
        int top = this.sky.antimatter$getTopSectionY(column);
        int bottom = this.sky.antimatter$getBottomSectionY();
        int bx = SectionPos.sectionToBlockCoord(pos.x());
        int bz = SectionPos.sectionToBlockCoord(pos.z());
        int[] lowest = new int[256];
        for (int i = 0; i < 256; i++) {
            lowest[i] = c.getLowestSourceY(i & 15, i >> 4);
        }
        for (int sy = top - 1; sy >= bottom; sy--) {
            DataLayer layer = this.storage.antimatter$getDataLayerToWrite(SectionPos.asLong(pos.x(), sy, pos.z()));
            if (layer == null) {
                continue;
            }
            int y0 = SectionPos.sectionToBlockCoord(sy);
            int y1 = y0 + 15;
            boolean below = false;
            boolean all15 = layer.isDefinitelyFilledWith(15);
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    int l2 = lowest[lx | lz << 4];
                    if (l2 > y1) {
                        continue;
                    }
                    int n = lz == 0 ? north.getLowestSourceY(lx, 15) : lowest[lx | (lz - 1) << 4];
                    int so = lz == 15 ? south.getLowestSourceY(lx, 0) : lowest[lx | (lz + 1) << 4];
                    int w = lx == 0 ? west.getLowestSourceY(15, lz) : lowest[(lx - 1) | lz << 4];
                    int e = lx == 15 ? east.getLowestSourceY(0, lz) : lowest[(lx + 1) | lz << 4];
                    int side = Math.max(Math.max(n, so), Math.max(w, e));
                    int lo = Math.max(y0, l2);
                    if (all15) {
                        layer.getData(); // vanilla's first write stores the data; the rest write 15 over 15
                    } else {
                        for (int y = y1; y >= lo; y--) {
                            layer.set(lx, y & 15, lz, 15);
                        }
                    }
                    // vanilla's entries for y from y1 down to lo: where y == l2 or y < side
                    if (l2 >= side) {
                        if (l2 >= y0) {
                            this.enqueueIncrease(BlockPos.asLong(bx + lx, l2, bz + lz),
                                    QueueEntry.increaseSkySourceInDirections(true, l2 < n, l2 < so, l2 < w, l2 < e));
                        }
                    } else {
                        for (int y = Math.min(y1, side - 1); y >= lo; y--) {
                            this.enqueueIncrease(BlockPos.asLong(bx + lx, y, bz + lz),
                                    QueueEntry.increaseSkySourceInDirections(y == l2, y < n, y < so, y < w, y < e));
                        }
                    }
                    if (l2 < y0) {
                        below = true;
                    }
                }
            }
            if (!below) {
                break;
            }
        }
    }

    @Override
    void begin() {
        this.lowest = this.sky.antimatter$getBottomSectionY();
    }

    /** Vanilla's hasLightDataAtOrBelow. */
    private boolean dataAtOrBelow(int sy) {
        return sy >= this.lowest;
    }

    /** Vanilla's getLowestSourceY: from the column's chunk, or the default where no chunk is loaded. */
    private int lowestSourceY(int x, int z, int def) {
        LightChunk c = this.chunkFor(x >> 4, z >> 4);
        return c == null ? def : c.getSkyLightSources().getLowestSourceY(x & 15, z & 15);
    }

    @Override
    void checkNode(long p) {
        int x = BlockPos.getX(p);
        int y = BlockPos.getY(p);
        int z = BlockPos.getZ(p);
        int s = this.slotOf(x, y, z);
        int lowestY = this.lightOn[s] ? this.lowestSourceY(x, z, Integer.MAX_VALUE) : Integer.MAX_VALUE;
        if (lowestY != Integer.MAX_VALUE) {
            this.updateSourcesInColumn(x, z, lowestY);
        }
        s = this.slotOf(x, y, z);
        if (this.layer[s] == null) {
            return;
        }
        if (y >= lowestY) {
            this.enqueueDecrease(p, REMOVE_SKY_SOURCE_ENTRY);
            this.enqueueIncrease(p, ADD_SKY_SOURCE_ENTRY);
        } else {
            int stored = this.get(s, x, y, z);
            if (stored > 0) {
                this.set(s, x, y, z, 0);
                this.enqueueDecrease(p, QueueEntry.decreaseAllDirections(stored));
            } else {
                this.enqueueDecrease(p, PULL_LIGHT_IN_ENTRY);
            }
        }
    }

    private void updateSourcesInColumn(int x, int z, int lowestY) {
        int bottom = SectionPos.sectionToBlockCoord(this.lowest);
        this.removeSourcesBelow(x, z, lowestY, bottom);
        this.addSourcesAbove(x, z, lowestY, bottom);
    }

    private void removeSourcesBelow(int x, int z, int minY, int bottomY) {
        if (minY <= bottomY) {
            return;
        }
        int sx = x >> 4;
        int sz = z >> 4;
        int top = minY - 1;
        for (int sy = SectionPos.blockToSectionCoord(top); this.dataAtOrBelow(sy); sy--) {
            if (!this.storing(sx, sy, sz)) {
                continue;
            }
            int y0 = SectionPos.sectionToBlockCoord(sy);
            for (int y = Math.min(y0 + 15, top); y >= y0; y--) {
                int s = this.slot(sx, sy, sz);
                if (this.get(s, x, y, z) != 15) {
                    return;
                }
                this.set(s, x, y, z, 0);
                this.enqueueDecrease(BlockPos.asLong(x, y, z), y == minY - 1 ? REMOVE_TOP_SKY_SOURCE_ENTRY : REMOVE_SKY_SOURCE_ENTRY);
            }
        }
    }

    private void addSourcesAbove(int x, int z, int maxY, int bottomY) {
        int sx = x >> 4;
        int sz = z >> 4;
        int neighbours = Math.max(
                Math.max(this.lowestSourceY(x - 1, z, Integer.MIN_VALUE), this.lowestSourceY(x + 1, z, Integer.MIN_VALUE)),
                Math.max(this.lowestSourceY(x, z - 1, Integer.MIN_VALUE), this.lowestSourceY(x, z + 1, Integer.MIN_VALUE)));
        int from = Math.max(maxY, bottomY);
        // vanilla's isAboveData: the column's top section is fixed during a run
        int top = this.sky.antimatter$getTopSectionY(SectionPos.asLong(sx, 0, sz));
        boolean noData = top == this.lowest;
        for (int sy = SectionPos.blockToSectionCoord(from); !(noData || sy >= top); sy++) {
            if (!this.storing(sx, sy, sz)) {
                continue;
            }
            int y0 = SectionPos.sectionToBlockCoord(sy);
            for (int y = Math.max(y0, from); y <= y0 + 15; y++) {
                int s = this.slot(sx, sy, sz);
                if (this.get(s, x, y, z) == 15) {
                    return;
                }
                this.set(s, x, y, z, 15);
                if (y < neighbours || y == maxY) {
                    this.enqueueIncrease(BlockPos.asLong(x, y, z), ADD_SKY_SOURCE_ENTRY);
                }
            }
        }
    }

    @Override
    void propagateIncrease(long p, int x, int y, int z, long entry, int level) {
        BlockState from = null;
        int empty = this.emptySectionsBelowIfAtBorder(x, y, z);
        for (Direction dir : DIRS) {
            if (!QueueEntry.shouldPropagateInDirection(entry, dir)) {
                continue;
            }
            int nx = x + dir.getStepX();
            int ny = y + dir.getStepY();
            int nz = z + dir.getStepZ();
            int s = this.slotOf(nx, ny, nz);
            if (this.layer[s] == null) {
                continue;
            }
            int stored = this.get(s, nx, ny, nz);
            if (level - 1 <= stored) {
                continue;
            }
            BlockState to = this.state(s, nx, ny, nz);
            int l = level - this.opacity(to, nx, ny, nz);
            if (l <= stored) {
                continue;
            }
            if (from == null) {
                from = QueueEntry.isFromEmptyShape(entry) ? AIR : this.state(this.slotOf(x, y, z), x, y, z);
            }
            long n = BlockPos.asLong(nx, ny, nz);
            if (!this.occludes(p, from, n, to, dir)) {
                s = this.slotOf(nx, ny, nz);
                this.set(s, nx, ny, nz, l);
                if (l > 1) {
                    this.enqueueIncrease(n, QueueEntry.increaseSkipOneDirection(l, emptyShape(to), dir.getOpposite()));
                }
                this.propagateFromEmptySections(nx, ny, nz, dir, l, true, empty);
            }
        }
    }

    @Override
    void propagateDecrease(long p, long entry) {
        int x = BlockPos.getX(p);
        int y = BlockPos.getY(p);
        int z = BlockPos.getZ(p);
        int empty = this.emptySectionsBelowIfAtBorder(x, y, z);
        int level = QueueEntry.getFromLevel(entry);
        for (Direction dir : DIRS) {
            if (!QueueEntry.shouldPropagateInDirection(entry, dir)) {
                continue;
            }
            int nx = x + dir.getStepX();
            int ny = y + dir.getStepY();
            int nz = z + dir.getStepZ();
            int s = this.slotOf(nx, ny, nz);
            if (this.layer[s] == null) {
                continue;
            }
            int stored = this.get(s, nx, ny, nz);
            if (stored == 0) {
                continue;
            }
            long n = BlockPos.asLong(nx, ny, nz);
            if (stored <= level - 1) {
                this.set(s, nx, ny, nz, 0);
                this.enqueueDecrease(n, QueueEntry.decreaseSkipOneDirection(stored, dir.getOpposite()));
                this.propagateFromEmptySections(nx, ny, nz, dir, stored, false, empty);
            } else {
                this.enqueueIncrease(n, QueueEntry.increaseOnlyOneDirection(stored, false, dir.getOpposite()));
            }
        }
    }

    /** Vanilla's countEmptySectionsBelowIfAtBorder. */
    private int emptySectionsBelowIfAtBorder(int x, int y, int z) {
        if ((y & 15) != 0) {
            return 0;
        }
        int lx = x & 15;
        int lz = z & 15;
        if (lx != 0 && lx != 15 && lz != 0 && lz != 15) {
            return 0;
        }
        int sx = x >> 4;
        int sy = y >> 4;
        int sz = z >> 4;
        int n = 0;
        while (!this.storing(sx, sy - n - 1, sz) && this.dataAtOrBelow(sy - n - 1)) {
            n++;
        }
        return n;
    }

    /** Vanilla's propagateFromEmptySections: light crossing a section edge also fills the column below it where the
     * sections it passes have no light data of their own. */
    private void propagateFromEmptySections(int x, int y, int z, Direction dir, int level, boolean increase, int empty) {
        if (empty == 0 || !crossedSectionEdge(dir, x & 15, z & 15)) {
            return;
        }
        int sx = x >> 4;
        int sz = z >> 4;
        int sy = (y >> 4) - 1;
        int last = sy - empty + 1;
        Direction back = dir.getOpposite();
        while (sy >= last) {
            if (!this.storing(sx, sy, sz)) {
                sy--;
                continue;
            }
            int y0 = SectionPos.sectionToBlockCoord(sy);
            int s = this.slot(sx, sy, sz);
            for (int ly = 15; ly >= 0; ly--) {
                long n = BlockPos.asLong(x, y0 + ly, z);
                if (increase) {
                    this.set(s, x, y0 + ly, z, level);
                    if (level > 1) {
                        this.enqueueIncrease(n, QueueEntry.increaseSkipOneDirection(level, true, back));
                    }
                } else {
                    this.set(s, x, y0 + ly, z, 0);
                    this.enqueueDecrease(n, QueueEntry.decreaseSkipOneDirection(level, back));
                }
            }
            sy--;
        }
    }

    private static boolean crossedSectionEdge(Direction dir, int lx, int lz) {
        return switch (dir) {
            case NORTH -> lz == 15;
            case SOUTH -> lz == 0;
            case WEST -> lx == 15;
            case EAST -> lx == 0;
            default -> false;
        };
    }
}
