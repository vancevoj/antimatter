package ee.vance.antimatter.chunks;

import ee.vance.antimatter.core.ForeignPatches;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;

class LayerIndexTest {
    @Test
    void onlyTheOriginalIdentityInItsOwnSlotQualifies() {
        Object first = new Object(), second = new Object();
        List<Object> layers = new ArrayList<>(List.of(first, second));
        LayerIndex index = new LayerIndex(layers, layers::indexOf);
        layers.set(0, new Object());
        assertEquals(1, index.bit(first, 0));
        assertEquals(2, index.bit(second, 1));
        assertEquals(0, index.bit(second, 0));
        assertEquals(0, index.bit(layers.getFirst(), 0));
        assertEquals(0, index.bit(first, -1));
        assertEquals(0, index.bit(first, 64));
        assertEquals(0, new LayerIndex(List.of(first, first), item -> 0).bit(first, 0));
        assertEquals(0, new LayerIndex(List.of(first, second), item -> 0).bit(first, 0));
        assertEquals(0, new LayerIndex(List.of(first), item -> 64).bit(first, 0));
        assertEquals(1L << 23, new LayerIndex(List.of(first), item -> 23).bit(first, 23));
        assertFalse(index.neverAdded(0));
    }

    @Test
    void customEqualityKeepsSetSemanticsAndRulesOutFurtherSkips() {
        record Custom(int code) {}
        Object first = new Object(), custom = new Custom(4);
        LayerIndex index = new LayerIndex(List.of(first, custom), item -> item == first ? 0 : 1);
        assertEquals(0, index.bit(custom, 1));
        assertEquals(0, index.bit(new Custom(4), 1));
        assertTrue(index.neverAdded(index.bit(first, 0)));
        index.record(index.bit(custom, 1));
        assertFalse(index.neverAdded(index.bit(first, 0)));
    }

    @Test
    void aBoundaryHookMustNotCaptureTheIterator() {
        String callback = "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
        var plain = new ForeignPatches.Hit("demo", "tail", callback + ")V", "Inject", "TAIL", "", false, true);
        var locals = new ForeignPatches.Hit("demo", "tail", callback + "Ljava/util/Iterator;)V", "Inject", "TAIL", "", false, true);
        var unknown = new ForeignPatches.Hit("demo", "head", callback + ")V", "Inject", "HEAD", "", false, false);
        assertTrue(EmptyLayers.outsideWalk(plain));
        assertFalse(EmptyLayers.outsideWalk(locals));
        assertFalse(EmptyLayers.outsideWalk(unknown));
    }

    @Test
    void independentWorkerAdditionsCanOnlyRetireSkips() throws InterruptedException {
        var layers = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            layers.add(new Object());
        }
        LayerIndex index = new LayerIndex(layers, layers::indexOf);
        CountDownLatch start = new CountDownLatch(1);
        var workers = new ArrayList<Thread>();
        for (int i = 0; i < 4; i++) {
            int first = i;
            workers.add(Thread.startVirtualThread(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                for (int id = first; id < 64; id += 4) {
                    if (id != 7) {
                        index.record(index.bit(layers.get(id), id));
                    }
                }
            }));
        }
        start.countDown();
        for (Thread worker : workers) {
            worker.join();
        }
        for (int i = 0; i < 64; i++) {
            assertEquals(i == 7, index.neverAdded(index.bit(layers.get(i), i)));
        }
        long bit = index.bit(layers.get(7), 7);
        index.record(bit);
        assertFalse(index.neverAdded(bit));
    }
}
