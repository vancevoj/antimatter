package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.probe.Watch;
import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.entity.EntitySectionStorage;

import java.util.Arrays;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * A storage's section IDs, ordered by the game's tree and rebuilt one x column at a time. Never retain
 * a section, entity, visibility decision or query answer. The existing walk still does all those reads.
 */
public final class SectionIndex implements LongIterator {
    public interface Provider {
        SectionIndex antimatter$sectionIndex();
    }

    private static final int SLOTS = 128;
    private static final int LIMIT = 1024;
    private static final int DIRTY = -1;
    private static final int OVERSIZE = -2;
    private static long hits, patches, builds, resumes;

    private static final class Column {
        int x;
        int length = DIRTY;
        long[] keys = new long[8];
        long range;
        int first, split, tail;
        boolean pending;
        long changed;

        void invalidate(long id) {
            // Stay lazy through bursts of loads and unloads. A single changed ID can be repaired in
            // place, even when the same section is removed and recreated several times before a read.
            if (length < 0 || (pending && changed != id)) {
                length = DIRTY;
                pending = false;
            } else {
                changed = id;
                pending = true;
            }
        }

        void repair(LongSortedSet ids) {
            pending = false;
            int at = Arrays.binarySearch(keys, 0, length, changed);
            // Observe the actual outcome of the write. A duplicate add or a failed remove changes nothing.
            boolean present = ids.contains(changed);
            if (present == (at >= 0)) return;
            range = Long.MIN_VALUE;
            if (present) {
                if (length == LIMIT) {
                    length = OVERSIZE;
                    return;
                }
                at = ~at;
                if (length == keys.length) keys = Arrays.copyOf(keys, length * 2);
                System.arraycopy(keys, at, keys, at + 1, length - at);
                keys[at] = changed;
                length++;
            } else {
                System.arraycopy(keys, at + 1, keys, at, length - at - 1);
                length--;
            }
        }

        void seek(long start, int z0, int z1) {
            long requested = ((long) z0 << 32) | (z1 & 0xffffffffL);
            if (requested == range) return;
            first = lower(start);
            split = -1;
            // Packed z is unsigned. Across zero the wanted IDs are at the two ends of the column.
            if (z0 < 0 && z1 >= 0 && z0 >= -0x200000 && z1 < 0x200000) {
                split = lower(SectionPos.asLong(x, 0, z1 + 1));
                tail = lower(SectionPos.asLong(x, 0, z0));
                if (split == 0) first = tail;
            }
            range = requested;
        }

        int lower(long key) {
            int at = Arrays.binarySearch(keys, 0, length, key);
            return at < 0 ? ~at : at;
        }
    }

    private final Column[] columns = new Column[SLOTS];
    private final LongSortedSet ids;
    private final Thread owner = Thread.currentThread();
    private EntityPresence presence;
    private volatile boolean unsafe;
    private boolean active;
    private long[] keys;
    private int cursor, length, split, tail;
    private long last;
    private LongIterator live;

    SectionIndex(LongSortedSet ids) {
        this.ids = ids;
    }

    public EntityPresence presence() {
        return unsafe ? null : presence;
    }

    public static SectionIndex create(Object storage, LongSortedSet ids, Class<?> entityClass) {
        try {
            if (!Feature.SIM_SECTION_INDEX.on() || !Feature.SIM_ENTITY_QUERY.onAtStart()
                    || storage.getClass() != EntitySectionStorage.class || ids.getClass() != LongAVLTreeSet.class) {
                return null;
            }
            String target = EntitySectionStorage.class.getName();
            String who = ForeignMixins.touching(target, Set.of("getOrCreateSection", "createSection", "remove"));
            if (who == null) who = ForeignMixins.exposing(target, Set.of("sectionIds"));
            if (who != null) {
                Guard.disable(Feature.SIM_SECTION_INDEX, "another mod can change section membership (" + who + ")");
                return null;
            }
            SectionIndex index = new SectionIndex(ids);
            if (ids.isEmpty()) index.presence = EntityPresence.create(entityClass);
            return index;
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_SECTION_INDEX, t);
            return null;
        }
    }

    /** Only the outer query borrows this cursor. Nested queries use the live tree, as do other threads. */
    public static SectionIndex begin(Object storage) {
        if (!(storage instanceof Provider provider) || !Feature.SIM_SECTION_INDEX.on()) return null;
        SectionIndex index = provider.antimatter$sectionIndex();
        return index != null && index.enter() ? index : null;
    }

    boolean enter() {
        if (owner != Thread.currentThread() || active || unsafe) return false;
        active = true;
        return true;
    }

    public void end() {
        active = false;
        keys = null;
        live = null;
    }

    public void beforeChange(long id) {
        try {
            if (unsafe) return;
            if (owner != Thread.currentThread()) {
                unsafe = true;
                Guard.disable(Feature.SIM_SECTION_INDEX, "entity sections changed off the storage thread");
                return;
            }
            int x = SectionPos.x(id);
            Column column = columns[x & (SLOTS - 1)];
            if (column != null && column.x == x) column.invalidate(id);
            // An iterator already holds its next tree node when a callback starts. Recreate that state
            // BEFORE the first edit, including edits by a nested query. Subsequent edits then affect the
            // actual tree iterator just as in the original walk. Never restart a callback.
            if (keys != null && live == null && cursor > 0) {
                live = ids.iterator(last);
                if (Watch.on()) resumes++;
            }
        } catch (Throwable t) {
            unsafe = true;
            Guard.fail(Feature.SIM_SECTION_INDEX, t);
        }
    }

    LongIterator run(int x, int z0, int z1) {
        keys = null;
        live = null;
        if (unsafe) return EntityQuery.runIterator(ids, x, z0, z1);
        try {
            long start = EntityQuery.runStart(x, z0, z1);
            int columnX = SectionPos.x(start);
            int slot = columnX & (SLOTS - 1);
            Column column = columns[slot];
            if (column == null) columns[slot] = column = new Column();
            if (column.x != columnX || column.length == DIRTY) {
                load(column, columnX);
                if (Watch.on()) builds++;
            } else if (column.pending) {
                column.repair(ids);
                if (Watch.on()) patches++;
            } else if (column.length >= 0 && Watch.on()) {
                hits++;
            }
            if (column.length >= 0) {
                column.seek(start, z0, z1);
                keys = column.keys;
                length = column.length;
                cursor = column.first;
                split = column.split;
                tail = column.tail;
                return this;
            }
        } catch (Throwable t) {
            keys = null;
            unsafe = true;
            Guard.fail(Feature.SIM_SECTION_INDEX, t);
        }
        return EntityQuery.runIterator(ids, x, z0, z1);
    }

    private void load(Column column, int x) {
        column.x = x;
        column.length = DIRTY;
        column.pending = false;
        column.range = Long.MIN_VALUE; // Block coordinates shifted into sections cannot reach Integer.MIN_VALUE.
        LongIterator it = EntityQuery.runIterator(ids, x, 0, 0);
        int n = 0;
        while (it.hasNext()) {
            long key = it.nextLong();
            if (SectionPos.x(key) != x) break;
            if (n == LIMIT) {
                column.length = OVERSIZE;
                return;
            }
            if (n == column.keys.length) column.keys = Arrays.copyOf(column.keys, n * 2);
            column.keys[n++] = key;
        }
        column.length = n;
    }

    @Override
    public boolean hasNext() {
        return live == null ? cursor < length : live.hasNext();
    }

    @Override
    public long nextLong() {
        if (live != null) return live.nextLong();
        if (cursor >= length) throw new NoSuchElementException();
        last = keys[cursor++];
        if (cursor == split) cursor = tail;
        return last;
    }

    static String stats() {
        return "Entity section index " + (Feature.SIM_SECTION_INDEX.on() ? "on" : "off") + ", " + hits
                + " column hits, " + patches + " single ID checks, " + builds + " rebuilds, " + resumes + " live resumes while watching";
    }
}
