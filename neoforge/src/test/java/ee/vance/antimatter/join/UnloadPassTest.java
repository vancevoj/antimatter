package ee.vance.antimatter.join;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class UnloadPassTest {
    @Test
    void ordinaryRequestsAndIncompleteFuturesNeverSpendRetries() {
        var pass = new UnloadPass();
        for (int i = 0; i < 50_000; i++) {
            pass.scheduled(0, true);
            pass.scheduled(2, false);
        }
        assertTrue(pass.canPoll(true));
        assertFalse(pass.canPoll(false));
    }

    @Test
    void onlyImmediateRetriesConsumeTheBudget() {
        var pass = new UnloadPass();
        for (int i = 0; i < UnloadPass.LIMIT; i++) {
            assertTrue(pass.canPoll(true));
            pass.scheduled(1, true);
        }
        assertFalse(pass.canPoll(true));
        assertFalse(pass.canPoll(false));
        assertTrue(new UnloadPass().canPoll(true));
    }

    @Test
    void completedFutureGivesServerAChanceToFinishGeneration() {
        var server = new ArrayDeque<Runnable>();
        var unloads = new ArrayDeque<Runnable>();
        var a = new Held(unloads);
        var b = new Held(unloads);
        a.schedule();
        b.schedule();
        a.refs = 1;
        b.refs = 1;
        server.add(() -> --a.refs);
        server.add(() -> --b.refs);
        // A vanilla unbounded drain would never get to the server tasks in this ordering.
        for (int round = 0; round < 2; round++) {
            a.pass = b.pass = new UnloadPass();
            int limit = 1000;
            while (a.pass.canPoll(true) && !unloads.isEmpty()) {
                assertTrue(--limit > 0);
                unloads.remove().run();
            }
            if (round == 0) {
                assertEquals(2, unloads.size());
                assertEquals(0, a.saves + b.saves);
            }
            while (!server.isEmpty()) server.remove().run();
        }
        assertTrue(unloads.isEmpty());
        assertEquals(1, a.saves);
        assertEquals(1, b.saves);
    }

    private static final class Held {
        private final Queue<Runnable> queue;
        private final CompletableFuture<Void> saved = CompletableFuture.completedFuture(null);
        private int refs;
        private int saves;
        private UnloadPass pass = new UnloadPass();

        Held(Queue<Runnable> queue) {
            this.queue = queue;
        }

        void schedule() {
            pass.scheduled(refs, saved.isDone());
            saved.thenRunAsync(() -> {
                if (refs != 0) schedule();
                else saves++;
            }, queue::add);
        }
    }
}
