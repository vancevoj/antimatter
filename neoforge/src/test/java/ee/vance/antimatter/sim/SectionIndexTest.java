package ee.vance.antimatter.sim;

import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import it.unimi.dsi.fastutil.longs.LongBidirectionalIterator;
import it.unimi.dsi.fastutil.longs.LongIterator;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

class SectionIndexTest {
    @Test
    void bothStructuralWritesHaveHooks() throws Exception {
        ClassNode storage = new ClassNode();
        try (var in = getClass().getResourceAsStream("/net/minecraft/world/level/entity/EntitySectionStorage.class")) {
            assertNotNull(in);
            new ClassReader(in).accept(storage, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        }
        List<String> writes = new ArrayList<>();
        for (var method : storage.methods) {
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals("it/unimi/dsi/fastutil/longs/LongSortedSet")
                        && Set.of("add", "remove", "clear", "addAll", "removeAll", "retainAll").contains(call.name)) {
                    writes.add(method.name + "." + call.name + call.desc);
                }
            }
        }
        assertEquals(2, writes.size());
        assertEquals(Set.of("createSection.add(J)Z", "remove.remove(J)Z"), Set.copyOf(writes));
    }

    private static final class Tree extends LongAVLTreeSet {
        int searches;

        @Override
        public LongBidirectionalIterator iterator(long from) {
            searches++;
            return super.iterator(from);
        }
    }

    @Test
    void onlyDemandForAChangedColumnReopensTheTree() {
        Tree ids = new Tree();
        SectionIndex index = new SectionIndex(ids);
        long a = SectionPos.asLong(3, 1, 1);
        ids.add(a);
        for (int i = 0; i < 100; i++) {
            assertEquals(List.of(a), read(index, 3, 0, 1));
            assertEquals(List.of(), read(index, 4, -2, 2));
        }
        assertEquals(2, ids.searches);
        long b = SectionPos.asLong(3, 0, 1);
        index.beforeChange(b);
        ids.add(b);
        index.beforeChange(a);
        ids.remove(a);
        assertEquals(List.of(), read(index, 4, 0, 1));
        assertEquals(2, ids.searches);
        assertEquals(List.of(b), read(index, 3, 0, 1));
        assertEquals(3, ids.searches);
    }

    @Test
    void isolatedEditsRepairTheSortedRangeWithoutReopeningTheTree() {
        Tree ids = new Tree();
        SectionIndex index = new SectionIndex(ids);
        long a = SectionPos.asLong(2, 1, 0);
        long b = SectionPos.asLong(2, 1, 1);
        long c = SectionPos.asLong(2, 1, -1);
        ids.add(a);
        ids.add(c);
        for (int z = 2; z < 8; z++) ids.add(SectionPos.asLong(2, 1, z));
        assertEquals(List.of(a, c), read(index, 2, -1, 1));
        index.beforeChange(b);
        ids.add(b); // Grow past eight keys, shift the negative run and invalidate the previous range.
        assertEquals(List.of(a, b, c), read(index, 2, -1, 1));
        index.beforeChange(a);
        ids.remove(a);
        assertEquals(List.of(b, c), read(index, 2, -1, 1));
        index.beforeChange(b);
        ids.remove(b);
        index.beforeChange(b);
        ids.add(b);
        assertEquals(List.of(b, c), read(index, 2, -1, 1));
        index.beforeChange(c);
        ids.remove(c);
        assertEquals(List.of(b), read(index, 2, -1, 1));
        assertEquals(1, ids.searches);
    }

    @Test
    void matchesTheTreeAcrossSignedCoordinatesSlotCollisionsAndChurn() {
        LongAVLTreeSet ids = new LongAVLTreeSet();
        SectionIndex index = new SectionIndex(ids);
        SplittableRandom random = new SplittableRandom(43);
        int[] columns = {-2097152, -129, -1, 0, 1, 127, 128, 2097151};
        for (int i = 0; i < 6000; i++) {
            int x = columns[random.nextInt(columns.length)];
            long key = SectionPos.asLong(x, random.nextInt(-3, 4), random.nextInt(-6, 7));
            index.beforeChange(key);
            if (!ids.remove(key)) ids.add(key);
            int z0 = random.nextInt(-10, 11);
            int z1 = z0 + random.nextInt(7);
            List<Long> expected = collect(EntityQuery.runIterator(ids, x, z0, z1), x, z0, z1);
            assertEquals(expected, read(index, x, z0, z1));
            assertEquals(expected, read(index, x, z0, z1));
        }
    }

    @Test
    void mutationsInsideCallbacksKeepTheTreeIteratorsNextNodeAndOrder() {
        for (int at = 0; at < 6; at++) {
            for (int edit = -1; edit < 13; edit++) {
                LongAVLTreeSet ids = new LongAVLTreeSet();
                for (int z = 0; z < 12; z += 2) ids.add(SectionPos.asLong(7, 0, z));
                SectionIndex index = new SectionIndex(ids);
                assertTrue(index.enter());
                LongIterator reference = EntityQuery.runIterator(ids, 7, 0, 12);
                LongIterator cached = index.run(7, 0, 12);
                for (int i = 0; i <= at; i++) assertEquals(reference.nextLong(), cached.nextLong());
                assertFalse(index.enter(), "a nested query must take its own tree iterator");
                for (int z : new int[]{edit, 17}) {
                    long key = SectionPos.asLong(7, 0, z);
                    index.beforeChange(key);
                    if (!ids.remove(key)) ids.add(key);
                }
                assertEquals(collect(reference, 7, 0, 12), collect(cached, 7, 0, 12));
                index.end();
                assertEquals(collect(EntityQuery.runIterator(ids, 7, 0, 12), 7, 0, 12), read(index, 7, 0, 12));
            }
        }
    }

    @Test
    void acrossZeroOnlyTheTwoMatchingRunsAreVisited() {
        LongAVLTreeSet ids = new LongAVLTreeSet();
        for (int z = -100; z <= 100; z++) ids.add(SectionPos.asLong(3, 0, z));
        SectionIndex index = new SectionIndex(ids);
        assertTrue(index.enter());
        LongIterator it = index.run(3, -2, 1);
        for (int z : new int[]{0, 1, -2, -1}) {
            assertTrue(it.hasNext());
            assertEquals(z, SectionPos.z(it.nextLong()));
        }
        assertFalse(it.hasNext());
        index.end();

        assertTrue(index.enter());
        it = index.run(3, -2, 1);
        assertEquals(0, SectionPos.z(it.nextLong()));
        assertEquals(1, SectionPos.z(it.nextLong()));
        long key = SectionPos.asLong(3, 1, -2);
        index.beforeChange(key);
        ids.add(key);
        assertEquals(List.of(SectionPos.asLong(3, 0, -2), key, SectionPos.asLong(3, 0, -1)), collect(it, 3, -2, 1));
        index.end();
    }

    @Test
    void anOversizeColumnFallsBackUntilItShrinks() {
        LongAVLTreeSet ids = new LongAVLTreeSet();
        for (int z = 0; z <= 1024; z++) ids.add(SectionPos.asLong(0, 0, z));
        SectionIndex index = new SectionIndex(ids);
        assertTrue(index.enter());
        assertNotSame(index, index.run(0, 0, 1024));
        index.end();
        long key = SectionPos.asLong(0, 0, 0);
        index.beforeChange(key);
        ids.remove(key);
        assertTrue(index.enter());
        assertSame(index, index.run(0, 0, 1024));
        assertEquals(1024, collect(index, 0, 0, 1024).size());
        index.end();
        index.beforeChange(key);
        ids.add(key);
        assertTrue(index.enter());
        assertNotSame(index, index.run(0, 0, 1024));
        index.end();
    }

    private static List<Long> read(SectionIndex index, int x, int z0, int z1) {
        assertTrue(index.enter());
        try {
            return collect(index.run(x, z0, z1), x, z0, z1);
        } finally {
            index.end();
        }
    }

    private static List<Long> collect(LongIterator it, int x, int z0, int z1) {
        List<Long> keys = new ArrayList<>();
        long end = EntityQuery.runEnd(x, z0, z1);
        while (it.hasNext()) {
            long key = it.nextLong();
            if (key > end) break;
            int z = SectionPos.z(key);
            if (z >= z0 && z <= z1) keys.add(key);
        }
        return keys;
    }
}
