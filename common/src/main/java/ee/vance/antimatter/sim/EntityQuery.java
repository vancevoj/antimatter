package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.simquery.ClassInstanceMultiMapAccess;
import ee.vance.antimatter.mixin.simquery.EntitySectionAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.core.SectionPos;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Set;

/**
 * Allocation-free entity box queries (feature sim.entityQuery, T0).
 *
 * <p>Vanilla walks every entity section of a query with {@code ClassInstanceMultiMap.iterator()}, which wraps the
 * backing {@code ArrayList} iterator in a Guava unmodifiable iterator: two objects per section per query, plus a
 * capturing lambda per query and, for typed queries, an unmodifiable view and another lambda per section. On a busy
 * server this one path was 40% of all server-thread allocation (matter/design/40 section 1.3).
 *
 * <p>Here the same lists are walked by index. Exactness: the section order is vanilla's (the same tree walk), the
 * entity order is the list order, and the iterator's fail-fast check is reproduced by reading the list's own
 * {@code modCount} before every element, so a callback that changes a section's list gets the same
 * {@link ConcurrentModificationException} at the same element as vanilla. Anything unexpected (a list that is not
 * a plain {@code ArrayList}, a foreign mixin on the replaced methods) and the vanilla code runs instead.
 */
public final class EntityQuery {
    @SuppressWarnings("deprecation")
    private static final sun.misc.Unsafe U = unsafe();
    private static final long MOD_COUNT = modCountOffset();
    private static final AbortableIterationConsumer.Continuation CONTINUE = AbortableIterationConsumer.Continuation.CONTINUE;
    private static final AbortableIterationConsumer.Continuation ABORT = AbortableIterationConsumer.Continuation.ABORT;

    /** 0 = not checked yet, 1 = ready, -1 = stepped aside. Read on every query; written once. */
    private static int state;

    /** Stats (racy across the client and server threads, informational only). */
    public static long queries, sections, fallbacks;

    private EntityQuery() {
    }

    /** True when the fast path may run. The first call does the one-time compatibility check. */
    public static boolean ready() {
        int s = state;
        if (s == 0) {
            s = check();
        }
        return s > 0 && Feature.SIM_ENTITY_QUERY.on();
    }

    private static synchronized int check() {
        if (state != 0) {
            return state;
        }
        int s = 1;
        try {
            if (U == null || MOD_COUNT < 0) {
                Guard.disable(Feature.SIM_ENTITY_QUERY, "no field access to ArrayList.modCount on this JVM");
                s = -1;
            } else {
                String who = ForeignMixins.touching("net.minecraft.world.level.entity.EntitySectionStorage",
                        Set.of("getEntities", "forEachAccessibleNonEmptySection"));
                if (who == null) {
                    who = ForeignMixins.touching("net.minecraft.world.level.entity.EntitySection", Set.of("getEntities"));
                }
                if (who == null) {
                    who = ForeignMixins.touching("net.minecraft.util.ClassInstanceMultiMap", Set.of());
                }
                if (who != null) {
                    Guard.disable(Feature.SIM_ENTITY_QUERY, "another mod owns the entity section walk (" + who + ")");
                    s = -1;
                } else {
                    Log.info("sim.entityQuery: entity box queries walk sections by index");
                }
            }
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_ENTITY_QUERY, t);
            s = -1;
        }
        state = s;
        return s;
    }

    // ------------------------------------------------------------------ storage level

    /**
     * {@code EntitySectionStorage.getEntities(AABB, consumer)} without the capturing lambda: vanilla's
     * {@code forEachAccessibleNonEmptySection} walk, calling the section walk directly.
     */
    public static <T extends EntityAccess> void storage(Long2ObjectMap<EntitySection<T>> sectionMap, LongSortedSet ids, SectionIndex index,
                                                        AABB box, AbortableIterationConsumer<T> consumer) {
        queries++;
        int x0 = SectionPos.posToSectionCoord(box.minX - 2.0);
        int y0 = SectionPos.posToSectionCoord(box.minY - 4.0);
        int z0 = SectionPos.posToSectionCoord(box.minZ - 2.0);
        int x1 = SectionPos.posToSectionCoord(box.maxX + 2.0);
        int y1 = SectionPos.posToSectionCoord(box.maxY + 0.0);
        int z1 = SectionPos.posToSectionCoord(box.maxZ + 2.0);
        for (int x = x0; x <= x1; x++) {
            long end = runEnd(x, z0, z1);
            LongIterator it = index == null ? runIterator(ids, x, z0, z1) : index.run(x, z0, z1);
            while (it.hasNext()) {
                long key = it.nextLong();
                if (key > end) {
                    break;
                }
                int y = SectionPos.y(key);
                int z = SectionPos.z(key);
                if (y >= y0 && y <= y1 && z >= z0 && z <= z1) {
                    EntitySection<T> section = sectionMap.get(key);
                    if (section != null && !section.isEmpty() && section.getStatus().isAccessible()
                            && section(section, box, consumer).shouldAbort()) {
                        return;
                    }
                }
            }
        }
    }

    /** Typed variant of {@link #storage}. */
    public static <T extends EntityAccess, U extends T> void storageTyped(Long2ObjectMap<EntitySection<T>> sectionMap, LongSortedSet ids, SectionIndex index,
                                                                          EntityTypeTest<T, U> test, AABB box,
                                                                          AbortableIterationConsumer<U> consumer) {
        queries++;
        int x0 = SectionPos.posToSectionCoord(box.minX - 2.0);
        int y0 = SectionPos.posToSectionCoord(box.minY - 4.0);
        int z0 = SectionPos.posToSectionCoord(box.minZ - 2.0);
        int x1 = SectionPos.posToSectionCoord(box.maxX + 2.0);
        int y1 = SectionPos.posToSectionCoord(box.maxY + 0.0);
        int z1 = SectionPos.posToSectionCoord(box.maxZ + 2.0);
        EntityPresence presence = index == null ? null : index.presence();
        if (presence != null && presence.absent(test, x0, z0, x1, z1)) return;
        for (int x = x0; x <= x1; x++) {
            long end = runEnd(x, z0, z1);
            LongIterator it = index == null ? runIterator(ids, x, z0, z1) : index.run(x, z0, z1);
            while (it.hasNext()) {
                long key = it.nextLong();
                if (key > end) {
                    break;
                }
                int y = SectionPos.y(key);
                int z = SectionPos.z(key);
                if (y >= y0 && y <= y1 && z >= z0 && z <= z1) {
                    EntitySection<T> section = sectionMap.get(key);
                    if (section != null && !section.isEmpty() && section.getStatus().isAccessible()
                            && sectionTyped(section, test, box, consumer).shouldAbort()) {
                        return;
                    }
                }
            }
        }
    }

    /**
     * Vanilla walks every section key of an x column (ordered by z, then y, both as unsigned bit fields) and filters
     * z and y. The keys whose z lies in [z0, z1] form one contiguous run of that order unless the range crosses z = 0
     * (then vanilla's whole column is walked, as vanilla does). Starting the tree iterator at the run and stopping
     * after it skips only keys vanilla filters out without a callback; from the first key in the run on, the iterator
     * steps exactly as vanilla's (same tree, same successor rule), so callbacks that change the tree behave the same. One
     * thing is left out on purpose: when a callback takes away the section right after the run (outside the box, but in
     * the same column), vanilla's iterator stands on a node that is no longer in the tree and goes on from there by chance.
     */
    public static LongIterator runIterator(LongSortedSet ids, int x, int z0, int z1) {
        long start = runStart(x, z0, z1);
        return start == Long.MIN_VALUE ? ids.iterator() : ids.iterator(start - 1L);
    }

    static long runStart(int x, int z0, int z1) {
        return (z0 < 0 && z1 >= 0) ? SectionPos.asLong(x, 0, 0) : SectionPos.asLong(x, 0, 0) | ((long) (z0 & 0x3FFFFF) << 20);
    }

    public static long runEnd(int x, int z0, int z1) {
        return (z0 < 0 && z1 >= 0) ? SectionPos.asLong(x, -1, -1) : SectionPos.asLong(x, 0, 0) | ((long) (z1 & 0x3FFFFF) << 20) | 0xFFFFFL;
    }

    // ------------------------------------------------------------------ section level

    /** {@code EntitySection.getEntities(AABB, consumer)}. */
    @SuppressWarnings("unchecked")
    public static <T extends EntityAccess> AbortableIterationConsumer.Continuation section(EntitySection<T> section, AABB box,
                                                                                         AbortableIterationConsumer<T> consumer) {
        sections++;
        ClassInstanceMultiMap<T> storage = ((EntitySectionAccess<T>) section).am$storage();
        List<T> list = ((ClassInstanceMultiMapAccess<T>) storage).am$allInstances();
        if (list.getClass() != ArrayList.class) {
            fallbacks++;
            for (T t : storage) {
                if (t.getBoundingBox().intersects(box) && consumer.accept(t).shouldAbort()) {
                    return ABORT;
                }
            }
            return CONTINUE;
        }
        // ArrayList.Itr: hasNext is cursor != size; next() fails fast when modCount moved.
        int expected = U.getInt(list, MOD_COUNT);
        for (int i = 0; i != list.size(); ) {
            if (U.getInt(list, MOD_COUNT) != expected) {
                throw new ConcurrentModificationException();
            }
            T t = list.get(i++);
            if (t.getBoundingBox().intersects(box) && consumer.accept(t).shouldAbort()) {
                return ABORT;
            }
        }
        return CONTINUE;
    }

    /** {@code EntitySection.getEntities(EntityTypeTest, AABB, consumer)}. */
    @SuppressWarnings("unchecked")
    public static <T extends EntityAccess, U extends T> AbortableIterationConsumer.Continuation sectionTyped(
            EntitySection<T> section, EntityTypeTest<T, U> test, AABB box, AbortableIterationConsumer<? super U> consumer) {
        sections++;
        ClassInstanceMultiMap<T> storage = ((EntitySectionAccess<T>) section).am$storage();
        Class<? extends T> type = test.getBaseClass();
        List<T> list = ((ClassInstanceMultiMapAccess<T>) storage).am$byClass().get(type);
        if (list == null || list.getClass() != ArrayList.class) {
            // First query for this class in this section (vanilla builds and caches the list), or an unknown list.
            fallbacks++;
            Collection<? extends T> collection = storage.find(type);
            if (collection.isEmpty()) {
                return CONTINUE;
            }
            for (T t : collection) {
                U u = test.tryCast(t);
                if (u != null && t.getBoundingBox().intersects(box) && consumer.accept(u).shouldAbort()) {
                    return ABORT;
                }
            }
            return CONTINUE;
        }
        if (list.isEmpty()) {
            return CONTINUE;
        }
        int expected = U.getInt(list, MOD_COUNT);
        for (int i = 0; i != list.size(); ) {
            if (U.getInt(list, MOD_COUNT) != expected) {
                throw new ConcurrentModificationException();
            }
            T t = list.get(i++);
            U u = test.tryCast(t);
            if (u != null && t.getBoundingBox().intersects(box) && consumer.accept(u).shouldAbort()) {
                return ABORT;
            }
        }
        return CONTINUE;
    }

    // ------------------------------------------------------------------ plumbing

    @SuppressWarnings("deprecation")
    private static sun.misc.Unsafe unsafe() {
        try {
            Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            return (sun.misc.Unsafe) f.get(null);
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private static long modCountOffset() {
        try {
            Field f = java.util.AbstractList.class.getDeclaredField("modCount");
            return U == null ? -1 : U.objectFieldOffset(f);
        } catch (Throwable t) {
            return -1;
        }
    }

    /** For tests: reads a list's modCount the way the fast path does. */
    static int modCount(List<?> list) {
        return U.getInt(list, MOD_COUNT);
    }
}
