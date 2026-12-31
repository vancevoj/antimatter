package ee.vance.antimatter.events;

import net.neoforged.bus.GeneratedEventListener;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventListener;
import net.neoforged.bus.api.ICancellableEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The generated dispatcher makes the bus's calls: same order, same cancel checks, same predicate, exceptions out. */
class CompilerTest {
    static final class Ev extends Event implements ICancellableEvent {
    }

    static final List<String> LOG = new ArrayList<>();

    static GeneratedEventListener listener(String name, Runnable r) {
        return new GeneratedEventListener() {
            @Override
            public void invoke(Event event) {
                LOG.add(name);
                r.run();
            }
        };
    }

    @Test
    void orderCancelAndPredicates() throws Exception {
        Ev holder[] = new Ev[1];
        List<Compiler.Step> steps = new ArrayList<>();
        steps.add(new Compiler.Step(Compiler.Kind.LISTENER, listener("l0", () -> {
        }), null, true));
        steps.add(new Compiler.Step(Compiler.Kind.CONSUMER, (Consumer<Object>) e -> LOG.add("c1"), null, false));
        steps.add(new Compiler.Step(Compiler.Kind.LISTENER, listener("cancel", () -> holder[0].setCanceled(true)), null, true));
        steps.add(new Compiler.Step(Compiler.Kind.LISTENER, listener("skipped", () -> {
        }), null, true));
        steps.add(new Compiler.Step(Compiler.Kind.LISTENER, listener("receives", () -> {
        }), null, false));
        steps.add(new Compiler.Step(Compiler.Kind.PREDICATE, (Predicate<Object>) e -> !((ICancellableEvent) e).isCanceled(), (Consumer<Object>) e -> LOG.add("pred"), false));
        steps.add(new Compiler.Step(Compiler.Kind.PREDICATE, (Predicate<Object>) e -> true, (Consumer<Object>) e -> LOG.add("always"), false));
        EventListener d = Compiler.compile(steps, "test");
        assertEquals("test", d.toString());
        LOG.clear();
        holder[0] = new Ev();
        d.invoke(holder[0]);
        assertEquals(List.of("l0", "c1", "cancel", "receives", "always"), LOG);
    }

    @Test
    void manyListenersSplitIntoParts() throws Exception {
        List<Compiler.Step> steps = new ArrayList<>();
        int n = Compiler.PER_METHOD * 3 + 7;
        for (int i = 0; i < n; i++) {
            String s = "l" + i;
            steps.add(new Compiler.Step(Compiler.Kind.CONSUMER, (Consumer<Object>) e -> LOG.add(s), null, false));
        }
        EventListener d = Compiler.compile(steps, "many");
        LOG.clear();
        d.invoke(new Ev());
        assertEquals(n, LOG.size());
        for (int i = 0; i < n; i++) {
            assertEquals("l" + i, LOG.get(i));
        }
    }

    @Test
    void exceptionsLeaveUnchanged() throws Exception {
        IllegalStateException boom = new IllegalStateException("boom");
        List<Compiler.Step> steps = List.of(
                new Compiler.Step(Compiler.Kind.CONSUMER, (Consumer<Object>) e -> LOG.add("before"), null, false),
                new Compiler.Step(Compiler.Kind.CONSUMER, (Consumer<Object>) e -> {
                    throw boom;
                }, null, false),
                new Compiler.Step(Compiler.Kind.CONSUMER, (Consumer<Object>) e -> LOG.add("after"), null, false));
        EventListener d = Compiler.compile(steps, "throws");
        LOG.clear();
        IllegalStateException got = assertThrows(IllegalStateException.class, () -> d.invoke(new Ev()));
        assertSame(boom, got);
        assertEquals(List.of("before"), LOG);
    }

    @Test
    void emptyIsShared() throws Exception {
        assertSame(Compiler.EMPTY, Compiler.compile(List.of(), "none"));
        assertTrue(Compiler.EMPTY.toString().contains("no listener"));
    }
}
