package rip.antimatter.events;

import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventListener;
import net.neoforged.bus.api.IEventBus;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodType;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A listener's exception leaves through every Antimatter dispatcher unchanged, and no Antimatter dispatcher frame is
 * in its stack trace (crash reports keep naming the listener's mod only).
 */
class HiddenFramesTest {
    public static final class Ev extends Event {
    }

    static final IllegalStateException BOOM = new IllegalStateException("boom");

    @Test
    void noDispatcherFrames() throws Throwable {
        IEventBus bus = BusBuilder.builder().build();
        bus.addListener(Ev.class, e -> {
        });
        bus.addListener(Ev.class, e -> {
            throw new IllegalStateException("boom");
        });
        // builds the bus's array (and throws like every post here)
        assertThrows(IllegalStateException.class, () -> bus.post(new Ev()));
        FastBus.useBus(bus);
        Bus b = new Bus(bus);
        AtomicReference<EventListener[]> ref = b.array(b.lists().get(Ev.class));
        EventListener[] orig = ref.get();
        EventListener counting = (EventListener) Hidden.create(Counting.class, MethodType.methodType(void.class, EventListener[].class), (Object) orig);
        EventListener compiled = FastBus.build(Ev.class, orig);
        for (EventListener head : new EventListener[]{counting, compiled}) {
            ref.set(new EventListener[]{head});
            IllegalStateException t = assertThrows(IllegalStateException.class, () -> bus.post(new Ev()));
            for (StackTraceElement el : t.getStackTrace()) {
                String c = el.getClassName();
                assertTrue(!c.matches("rip\\.antimatter\\.(?!shaders\\.).*") || c.startsWith(HiddenFramesTest.class.getName()), c);
            }
            assertTrue(head.toString().contains("the same 2 listeners in order"), head.toString());
        }
        ref.set(orig);
        assertSame(orig, ref.get());
    }
}
