package ee.vance.antimatter.worldgen;

import org.junit.jupiter.api.Test;

import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Two structures ask the same template for blocks it was never asked for, at the same moment, as StructureTemplate.Palette does it. */
class SharedTableTest {
    /** What went wrong in one of the two, or null. Each waits inside its search until the other one is searching too, and the second
     * one until the first has put its answer in: what then happens does not depend on who is faster. */
    private static Throwable twoAtOnce(Map<String, List<String>> table, String one, String two) throws Exception {
        AtomicReference<Throwable> wrong = new AtomicReference<>();
        CountDownLatch both = new CountDownLatch(2), answered = new CountDownLatch(1);
        Thread[] cores = new Thread[2];
        for (int i = 0; i < 2; i++) {
            boolean second = i == 1;
            String block = second ? two : one;
            cores[i] = new Thread(() -> {
                try {
                    List<String> got = table.computeIfAbsent(block, b -> {
                        both.countDown();
                        try {
                            both.await(300, TimeUnit.MILLISECONDS); // the same block, or the same row of the table: the other one waits outside
                            if (second) answered.await(300, TimeUnit.MILLISECONDS);
                        } catch (InterruptedException e) {
                            throw new IllegalStateException(e);
                        }
                        return List.of(b);
                    });
                    assertEquals(List.of(block), got);
                } catch (Throwable t) {
                    wrong.set(t);
                } finally {
                    if (!second) answered.countDown();
                }
            });
            cores[i].start();
        }
        for (Thread t : cores) {
            t.join(10_000);
            assertFalse(t.isAlive());
        }
        return wrong.get();
    }

    @Test
    void theGamesOwnTableBreaks() throws Exception {
        assertInstanceOf(ConcurrentModificationException.class, twoAtOnce(new HashMap<>(), "structure block", "jigsaw"));
        assertInstanceOf(ConcurrentModificationException.class, twoAtOnce(new HashMap<>(), "jigsaw", "jigsaw"));
    }

    @Test
    void theSharedOneDoesNot() throws Exception {
        for (int i = 0; i < 5; i++) {
            Map<String, List<String>> table = SharedTable.of(new HashMap<>());
            assertNull(twoAtOnce(table, "structure block", "jigsaw"));
            assertNull(twoAtOnce(table, "chest", "chest"));
            assertEquals(3, table.size());
        }
    }

    @Test
    void whatIsInItStaysAndForeignTablesToo() {
        Map<String, List<String>> before = new HashMap<>(Map.of("jigsaw", List.of("a")));
        assertEquals(before, SharedTable.of(before));
        Map<String, List<String>> foreign = new TreeMap<>();
        assertSame(foreign, SharedTable.of(foreign));
        assertNull(SharedTable.of(null));
    }
}
