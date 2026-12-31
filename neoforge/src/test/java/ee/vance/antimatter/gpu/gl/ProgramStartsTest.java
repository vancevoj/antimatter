package ee.vance.antimatter.gpu.gl;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ProgramStartsTest {
    /** A driver without a card. */
    private static final class Fake implements ProgramStarts.Driver {
        boolean parallel = true;
        int size = 4;
        long now, perTake;
        final List<String> calls = new ArrayList<>();
        final Map<Integer, String> programs = new HashMap<>();
        final Set<Integer> finished = new HashSet<>();
        final Set<String> disk = new HashSet<>();
        private int next = 1;

        @Override
        public boolean parallel() {
            return parallel;
        }

        @Override
        public int start(ProgramStarts.Sources s) {
            calls.add("start " + s.vsh());
            programs.put(next, s.vsh());
            return next++;
        }

        @Override
        public boolean done(int program) {
            return finished.contains(program);
        }

        @Override
        public byte[] take(int program) {
            String v = programs.remove(program);
            calls.add((finished.contains(program) ? "take " : "wait ") + v);
            now += perTake;
            return v.startsWith("bad") ? null : new byte[size];
        }

        @Override
        public void drop(int program) {
            calls.add("drop " + programs.remove(program));
        }

        @Override
        public boolean onDisk(String key) {
            return disk.contains(key);
        }

        @Override
        public void save(String key, byte[] binary) {
            disk.add(key);
        }

        @Override
        public long nanos() {
            return now;
        }
    }

    private final Fake driver = new Fake();
    private final ProgramStarts starts = new ProgramStarts(driver);

    private void start(String... names) {
        for (String n : names) starts.start("key " + n, new ProgramStarts.Sources(n, null, "f", null, List.of("Position")));
    }

    @Test
    void allAtOnceAndTakenInWhenTheyAreDone() {
        start("a", "b", "c", "a");
        assertEquals(List.of("start a", "start b", "start c"), driver.calls, "the same program once");
        assertEquals(3, starts.poll());
        assertEquals(3, driver.calls.size(), "nobody is waited for");
        driver.finished.addAll(Set.of(1, 3));
        assertEquals(1, starts.poll());
        assertEquals(Set.of("key a", "key c"), driver.disk);
        assertArrayEquals(new byte[4], starts.need("key a"));
        assertNull(starts.need("key a"), "from the disk the second time");
        assertNull(starts.need("key x"), "never started");
    }

    @Test
    void oneThatIsNeededNowIsWaitedForAndNotCompiledTwice() {
        start("a");
        assertArrayEquals(new byte[4], starts.need("key a"));
        assertEquals(List.of("start a", "wait a"), driver.calls);
        assertEquals(0, starts.poll());
    }

    @Test
    void withoutThreadsOfTheDriverOneProgramACall() {
        driver.parallel = false;
        start("a", "b", "c");
        assertEquals(List.of(), driver.calls);
        assertEquals(2, starts.poll());
        assertEquals(2, driver.calls.size());
        assertNull(starts.need("key c"), "not begun: the link itself is as quick");
        assertEquals(0, starts.poll(), "and it is not made a second time");
        assertEquals(List.of("start a", "wait a", "start b", "wait b"), driver.calls);
    }

    @Test
    void whatIsOnTheDiskIsNotStarted() {
        driver.disk.add("key a");
        start("a");
        assertEquals(List.of(), driver.calls);
        assertEquals(0, starts.poll());
    }

    @Test
    void oneThatDoesNotLinkIsLeftToTheRealLink() {
        start("bad");
        driver.finished.add(1);
        assertEquals(0, starts.poll());
        assertNull(starts.need("key bad"));
        assertEquals(Set.of(), driver.disk);
    }

    @Test
    void takingInStopsAfterItsTime() {
        driver.perTake = ProgramStarts.BUDGET_NS * 2 / 3;
        start("a", "b", "c", "d");
        driver.finished.addAll(Set.of(1, 2, 3, 4));
        assertEquals(2, starts.poll());
        assertEquals(0, starts.poll());
    }

    @Test
    void anotherPackWasChosen() {
        start("a", "b");
        driver.finished.add(1);
        starts.poll();
        starts.forget();
        assertEquals("drop b", driver.calls.get(driver.calls.size() - 1));
        assertNull(starts.need("key a"));
        assertEquals(0, starts.poll());
        assertEquals(Set.of("key a"), driver.disk, "the finished one is not lost");
    }

    @Test
    void memoryHasALimit() {
        driver.size = (int) (ProgramStarts.MAX_BYTES / 2);
        start("a", "b", "c");
        driver.finished.addAll(Set.of(1, 2, 3));
        while (starts.poll() > 0) ;
        assertNull(starts.need("key a"), "the oldest went, it is on the disk");
        assertEquals(driver.size, starts.need("key c").length);
    }
}
