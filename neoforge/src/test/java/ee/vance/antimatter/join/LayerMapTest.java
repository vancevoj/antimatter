package ee.vance.antimatter.join;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class LayerMapTest {
    private static final class Buffer {
        final Thread owner = Thread.currentThread();
        final int layer;
        boolean closed;

        private Buffer(int layer) {
            this.layer = layer;
        }

        void close() {
            assertSame(owner, Thread.currentThread());
            closed = true;
        }
    }

    private static Map<Integer, Buffer> layers(AtomicInteger creations) {
        Map<Integer, Buffer> result = new HashMap<>();
        for (int i = 0; i < 5; i++) {
            result.put(i, new Buffer(i));
            creations.incrementAndGet();
        }
        return result;
    }

    private static LayerMap<Integer, Buffer> reserve(LayerMap.Counts view, AtomicInteger creations) {
        return new LayerMap<>(view, () -> layers(creations), task -> fail("unexpected handoff"), Buffer::close);
    }

    @Test
    void aViewBuildsOnlyNeededSectionsAndClosesEveryCreatedLayer() {
        var view = new LayerMap.Counts();
        var creations = new AtomicInteger();
        for (int i = 0; i < 15_000; i++) {
            var slot = reserve(view, creations);
            assertTrue(slot.belongsTo(view));
            assertTrue(slot.pending());
            if (i % 5 == 0) {
                slot.prepare();
                slot.prepare();
                for (int j = 0; j < 5; j++) {
                    Buffer b = slot.get(j);
                    assertEquals(j, b.layer);
                    assertSame(b, slot.get(j));
                    assertFalse(b.closed);
                }
                assertNull(slot.get(-1));
            }
            slot.forRelease().forEach(Buffer::close);
            if (i % 5 == 0) {
                assertTrue(slot.values().stream().allMatch(v -> v.closed));
            }
        }
        assertEquals(15_000, view.reserved);
        assertEquals(3_000, view.activated);
        assertEquals(12_000, view.discarded);
        assertEquals(15_000, creations.get());
    }

    @Test
    void directLookupBeforeSchedulingAndLateLookupAfterRelease() {
        var view = new LayerMap.Counts();
        var creations = new AtomicInteger();
        var slot = reserve(view, creations);
        Buffer b = slot.get(3);
        assertFalse(b.closed);
        assertEquals(5, creations.get());
        slot.prepare();
        assertSame(b, slot.get(3));
        var late = reserve(view, creations);
        assertTrue(late.forRelease().isEmpty());
        assertTrue(late.forRelease().isEmpty());
        assertEquals(5, creations.get());
        assertTrue(late.get(2).closed);
        assertTrue(late.values().stream().allMatch(v -> v.closed));
        assertEquals(1, view.discarded);
    }

    @Test
    void workersSeeTheOriginalFullyBuiltMapWithoutAnyRenderThreadHandoff() throws Exception {
        var view = new LayerMap.Counts();
        var creations = new AtomicInteger();
        var slot = reserve(view, creations);
        slot.prepare();
        Thread owner = Thread.currentThread();
        try (var workers = Executors.newFixedThreadPool(4)) {
            var reads = new CompletableFuture<?>[1000];
            for (int i = 0; i < reads.length; i++) {
                reads[i] = CompletableFuture.runAsync(() -> {
                    for (int j = 0; j < 5; j++) {
                        Buffer b = slot.get(j);
                        assertSame(owner, b.owner);
                        assertEquals(j, b.layer);
                    }
                }, workers);
            }
            CompletableFuture.allOf(reads).get();
        }
        assertEquals(5, creations.get());
    }

    @Test
    void aStalledRenderThreadCannotTrapAWorkerOrLoseTheQueuedCreation() {
        CompletableFuture<Void> task = new CompletableFuture<>();
        var failure = assertThrows(IllegalStateException.class, () -> LayerMap.await(task, 1, TimeUnit.MILLISECONDS));
        assertInstanceOf(TimeoutException.class, failure.getCause());
        assertTrue(failure.getMessage().contains("join.sectionBuffers"));
        assertFalse(task.isDone());
        assertTrue(task.complete(null));
        LayerMap.await(task, 1, TimeUnit.MILLISECONDS);
    }

    @Test
    void propagatesRealCreationFailureAndRestoresInterruption() {
        var cause = new RuntimeException();
        var failed = CompletableFuture.<Void>failedFuture(cause);
        var failure = assertThrows(IllegalStateException.class, () -> LayerMap.await(failed, 1, TimeUnit.SECONDS));
        assertSame(cause, failure.getCause());
        var task = new CompletableFuture<Void>();
        Thread.currentThread().interrupt();
        try {
            assertThrows(IllegalStateException.class, () -> LayerMap.await(task, 1, TimeUnit.SECONDS));
            assertTrue(Thread.currentThread().isInterrupted());
            assertFalse(task.isDone());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void unusualFirstWorkerLookupRunsTheWholeFactoryOnceOnItsOwner() throws Exception {
        var view = new LayerMap.Counts();
        var creations = new AtomicInteger();
        try (var render = Executors.newSingleThreadExecutor(); var workers = Executors.newFixedThreadPool(4)) {
            Thread owner = render.submit(Thread::currentThread).get();
            var slot = render.submit(() -> new LayerMap<>(view, () -> layers(creations),
                    job -> CompletableFuture.runAsync(job, render), Buffer::close)).get();
            var reads = new CompletableFuture<?>[100];
            for (int i = 0; i < reads.length; i++) {
                reads[i] = CompletableFuture.runAsync(() -> assertSame(owner, slot.get(4).owner), workers);
            }
            CompletableFuture.allOf(reads).get();
            assertEquals(1, view.activated);
            assertEquals(5, creations.get());
        }
    }
}
