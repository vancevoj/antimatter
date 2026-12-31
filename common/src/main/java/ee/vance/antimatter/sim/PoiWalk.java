package ee.vance.antimatter.sim;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiSection;
import net.minecraft.world.entity.ai.village.poi.PoiType;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.Spliterator;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The game's search for points of interest in a square (beds, job sites, portals), as one lazy walk over the sections
 * that exist, not over every height of every chunk through nested streams. Chunks x fastest then z, sections from below,
 * types and records in the order of the game's own maps: the same records in the same order, looked at only as far as the
 * caller reads.
 */
public final class PoiWalk implements Spliterator<PoiRecord> {
    /** What the patch adds to the storage: the sections of a chunk that hold anything, read from disk if need be. */
    public interface Columns {
        PoiSection[] am$column(int x, int z);
    }

    public static long searches, columns;

    private final Columns storage;
    private final Predicate<Holder<PoiType>> type;
    private final Predicate<? super PoiRecord> occupancy;
    private final int x0, x1, z1, centerX, centerZ, radius;
    private int x, z, at;
    private PoiSection[] column;
    private Iterator<Map.Entry<Holder<PoiType>, Set<PoiRecord>>> types;
    private Iterator<PoiRecord> records;

    public PoiWalk(Columns storage, Predicate<Holder<PoiType>> type, BlockPos center, int radius, PoiManager.Occupancy occupancy) {
        int chunks = Math.floorDiv(radius, 16) + 1, cx = center.getX() >> 4, cz = center.getZ() >> 4;
        this.storage = storage;
        this.type = type;
        this.occupancy = occupancy.getTest();
        this.x0 = cx - chunks;
        this.x1 = cx + chunks;
        this.z1 = cz + chunks;
        this.x = this.x0;
        this.z = cz - chunks;
        this.centerX = center.getX();
        this.centerZ = center.getZ();
        this.radius = radius;
        searches++;
    }

    @Override
    public boolean tryAdvance(Consumer<? super PoiRecord> action) {
        while (true) {
            while (this.records != null && this.records.hasNext()) {
                PoiRecord r = this.records.next();
                if (this.occupancy.test(r) && Math.abs(r.getPos().getX() - this.centerX) <= this.radius && Math.abs(r.getPos().getZ() - this.centerZ) <= this.radius) {
                    action.accept(r);
                    return true;
                }
            }
            this.records = null;
            if (this.types != null && this.types.hasNext()) {
                Map.Entry<Holder<PoiType>, Set<PoiRecord>> e = this.types.next();
                if (this.type.test(e.getKey())) this.records = e.getValue().iterator();
                continue;
            }
            this.types = null;
            if (this.column != null && this.at < this.column.length) {
                this.types = this.column[this.at++].byType.entrySet().iterator();
                continue;
            }
            if (this.z > this.z1) return false;
            this.column = this.storage.am$column(this.x, this.z);
            this.at = 0;
            columns++;
            if (this.x++ == this.x1) {
                this.x = this.x0;
                this.z++;
            }
        }
    }

    @Override
    public Spliterator<PoiRecord> trySplit() {
        return null;
    }

    @Override
    public long estimateSize() {
        return Long.MAX_VALUE;
    }

    @Override
    public int characteristics() {
        return ORDERED | NONNULL;
    }

    public static String stats() {
        return "searches for points of interest " + searches + ", chunks looked at " + columns;
    }
}
