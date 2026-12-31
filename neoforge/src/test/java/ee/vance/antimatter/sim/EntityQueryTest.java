package ee.vance.antimatter.sim;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** The fast path's fail-fast check reads ArrayList.modCount exactly as ArrayList's own iterator does. */
class EntityQueryTest {
    @Test
    void modCountTracksStructuralChangesOnly() {
        List<Integer> list = new ArrayList<>(List.of(1, 2, 3));
        int m0 = EntityQuery.modCount(list);
        list.set(0, 9);
        assertEquals(m0, EntityQuery.modCount(list), "set is not structural");
        list.add(4);
        assertNotEquals(m0, EntityQuery.modCount(list));
        int m1 = EntityQuery.modCount(list);
        list.remove(Integer.valueOf(4));
        assertNotEquals(m1, EntityQuery.modCount(list));
    }

    /** Same visits and the same exception point as the iterator, for removal and addition at every position. */
    @Test
    void indexWalkMatchesIteratorSemantics() {
        for (int size = 0; size < 6; size++) {
            for (int at = 0; at < size; at++) {
                for (int op = 0; op < 3; op++) {
                    assertEquals(iteratorWalk(size, at, op), indexWalk(size, at, op), "size " + size + " at " + at + " op " + op);
                }
            }
        }
    }

    private static List<Integer> make(int size) {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            l.add(i);
        }
        return l;
    }

    private static void mutate(List<Integer> l, int op) {
        switch (op) {
            case 0 -> l.add(99);
            case 1 -> l.remove(0);
            default -> {
                l.add(98);
                l.remove(l.size() - 1);
            }
        }
    }

    private static String iteratorWalk(int size, int at, int op) {
        List<Integer> l = make(size);
        StringBuilder sb = new StringBuilder();
        try {
            int i = 0;
            for (Iterator<Integer> it = l.iterator(); it.hasNext(); ) {
                int v = it.next();
                sb.append(v).append(',');
                if (i++ == at) {
                    mutate(l, op);
                }
            }
        } catch (ConcurrentModificationException e) {
            sb.append("CME");
        }
        return sb.toString();
    }

    private static String indexWalk(int size, int at, int op) {
        List<Integer> l = make(size);
        StringBuilder sb = new StringBuilder();
        try {
            int expected = EntityQuery.modCount(l);
            int n = 0;
            for (int i = 0; i != l.size(); ) {
                if (EntityQuery.modCount(l) != expected) {
                    throw new ConcurrentModificationException();
                }
                int v = l.get(i++);
                sb.append(v).append(',');
                if (n++ == at) {
                    mutate(l, op);
                }
            }
        } catch (ConcurrentModificationException e) {
            sb.append("CME");
        }
        return sb.toString();
    }
}
