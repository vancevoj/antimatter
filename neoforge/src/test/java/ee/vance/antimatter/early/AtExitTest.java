package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exit work never holds the JVM past its budget, and quick work still finishes. */
class AtExitTest {
    @Test
    void blockedTaskIsLeftBehindWithinBudget() {
        AtomicBoolean quick = new AtomicBoolean();
        CountDownLatch never = new CountDownLatch(1);
        List<AtExit.Task> tasks = List.of(
                new AtExit.Task("blocked", () -> {
                    try {
                        never.await();
                    } catch (InterruptedException ignored) {
                    }
                }),
                new AtExit.Task("quick", () -> quick.set(true)));
        long t0 = System.nanoTime();
        List<String> late = AtExit.run(tasks, 300);
        long ms = (System.nanoTime() - t0) / 1_000_000L;
        assertTrue(ms < 1500, "returned after " + ms + " ms");
        assertTrue(quick.get());
        assertEquals(List.of("Antimatter at exit: blocked"), late);
    }

    @Test
    void throwingTaskDoesNotStopTheOthers() {
        AtomicBoolean ran = new AtomicBoolean();
        List<String> late = AtExit.run(List.of(new AtExit.Task("throws", () -> {
            throw new IllegalStateException("x");
        }), new AtExit.Task("after", () -> ran.set(true))), 1000);
        assertTrue(late.isEmpty());
        assertTrue(ran.get());
    }
}
