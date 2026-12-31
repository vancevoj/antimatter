package ee.vance.antimatter.events;

import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.EventListener;
import net.neoforged.bus.api.IEventBus;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The poller's whole life cycle on a real bus: wrap, count, compile, route, survive repeated passes, follow a new
 * registration (the bus rebuilds its array, the poller wraps the new one), and give the vanilla result throughout.
 */
class FastBusPollTest {
    @Test
    void lifeCycle() throws Throwable {
        IEventBus bus = BusBuilder.builder().build();
        bus.register(BenchListeners.class);
        BenchListeners.Stage[] stages = {BenchListeners.Stage.S0, BenchListeners.Stage.S1, BenchListeners.Stage.S2, BenchListeners.Stage.S3,
                BenchListeners.Stage.S4, BenchListeners.Stage.S5, BenchListeners.Stage.S6, BenchListeners.Stage.S7};
        Runnable frame = () -> {
            for (BenchListeners.Stage s : stages) {
                bus.post(new BenchListeners.StageEv(s));
            }
            for (int i = 0; i < 12; i++) {
                bus.post(new BenchListeners.LayerEv("layer" + i));
            }
        };
        // vanilla reference: sink after 40 frames
        BenchListeners.sink = 7;
        for (int i = 0; i < 40; i++) {
            frame.run();
        }
        long expect = BenchListeners.sink;

        FastBus.useBus(bus);
        Bus b = new Bus(bus);
        AtomicReference<EventListener[]> ref = b.array(b.lists().get(BenchListeners.StageEv.class));
        EventListener[] orig = ref.get();
        var initial = FastBus.registrations(BenchListeners.StageEv.class);
        assertTrue(initial.unchanged());
        BenchListeners.sink = 7;
        for (int i = 0; i < 40; i++) {
            if (i % 5 == 0) {
                FastBus.poll();
            }
            frame.run();
        }
        assertEquals(expect, BenchListeners.sink);
        EventListener[] now = ref.get();
        assertEquals(1, now.length);
        assertTrue(initial.unchanged());
        assertEquals(java.util.List.of(orig), FastBus.registrations(BenchListeners.StageEv.class).listeners());
        assertTrue(now[0] instanceof Head, now[0].getClass().getName());
        assertTrue(now[0].toString().contains("routed"), now[0].toString());

        // a new registration: the bus rebuilds its array on the next post, the poller wraps the new one
        AtomicInteger added = new AtomicInteger();
        bus.addListener(BenchListeners.StageEv.class, e -> added.incrementAndGet());
        frame.run();
        assertEquals(8, added.get());
        assertTrue(!initial.unchanged());
        assertNotSame(orig, ref.get());
        int before = FastBus.rewraps;
        for (int i = 0; i < 20; i++) {
            if (i % 5 == 0) {
                FastBus.poll();
            }
            frame.run();
        }
        assertEquals(8 + 20 * 8, added.get());
        assertTrue(FastBus.rewraps > before);
        assertEquals(1, ref.get().length);
        assertTrue(ref.get()[0] instanceof Head);
        assertTrue(ref.get()[0].toString().contains("the same 49 listeners"), ref.get()[0].toString());
    }
}
