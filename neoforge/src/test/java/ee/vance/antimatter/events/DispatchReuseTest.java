package ee.vance.antimatter.events;

import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventListener;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.SubscribeEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

public class DispatchReuseTest {
    public static final class Tick extends Event implements ICancellableEvent {
        final Object key;

        Tick(Object key) {
            this.key = key;
        }
    }

    public static final class Old {
        @SubscribeEvent public static void before(Tick event) {}
    }

    public static final class Replacement {
        @SubscribeEvent public static void after(Tick event) {}
    }

    @Test
    void registrationIdentityIsScopedToOnePassEvenAtTheSameCount() throws Exception {
        var bus = BusBuilder.builder().build();
        Bus access = new Bus(bus);
        bus.register(Old.class);
        bus.post(new Tick(null));
        Object list = access.lists().get(Tick.class);
        EventListener first = access.array(list).get()[0];
        FastBus.Scan pass = new FastBus.Scan(access);
        int scans = FastBus.scans;
        assertEquals("before", pass.lookup(first).getName());
        bus.unregister(Old.class);
        bus.register(Replacement.class);
        bus.post(new Tick(null));
        EventListener second = access.array(access.lists().get(Tick.class)).get()[0];
        assertNull(pass.lookup(second), "an unknown listener cannot inherit a routing proof");
        assertEquals(scans + 1, FastBus.scans);
        FastBus.Scan next = new FastBus.Scan(access);
        assertEquals("after", next.lookup(second).getName());
        assertNull(next.lookup(first));
        assertEquals(scans + 2, FastBus.scans);
    }

    private static Routed dispatcher(List<String> calls) throws Exception {
        var field = Tick.class.getDeclaredField("key");
        var guard = new GuardAnalysis.Result(field, new GuardAnalysis.Test(GuardAnalysis.Kind.INSTANCE,
                "java/lang/Number", new GuardAnalysis.Leaf(true), new GuardAnalysis.Leaf(false)));
        Consumer<Tick> guarded = e -> {
            if (e.key instanceof Number) calls.add("number");
        };
        List<Compiler.Step> steps = List.of(
                new Compiler.Step(Compiler.Kind.CONSUMER, (Consumer<Tick>) e -> calls.add("first"), null, false),
                new Compiler.Step(Compiler.Kind.CONSUMER, guarded, null, false),
                new Compiler.Step(Compiler.Kind.CONSUMER, (Consumer<Tick>) e -> calls.add("last"), null, true));
        var plan = new FastBus.Plan(Tick.class, new EventListener[3], steps,
                new GuardAnalysis.Result[]{null, guard, null}, Selector.of(field), new Method[3]);
        return new Routed(plan, Compiler.compile(steps, "full"));
    }

    @Test
    void classHintsStayInOneTableAndValidateEveryHitAcrossThreads() throws Exception {
        Routed a = dispatcher(new ArrayList<>());
        Routed b = dispatcher(new ArrayList<>());
        Routed.Table table = new Routed.Table(16);
        table.put(String.class, a);
        table.put(Integer.class, b);
        table.pendingClass = Double.class;
        Routed.Table expanded = table.copy(32);
        expanded.put(Double.class, b);
        assertNull(expanded.pendingClass);
        assertNull(table.get(Double.class, true));
        assertSame(b, expanded.get(Double.class, true));
        Runnable first = () -> {
            for (int i = 0; i < 4096; i++) assertSame(a, expanded.get(String.class, true));
        };
        Runnable second = () -> {
            for (int i = 0; i < 4096; i++) assertSame(b, expanded.get(Integer.class, true));
        };
        CompletableFuture.allOf(CompletableFuture.runAsync(first), CompletableFuture.runAsync(second)).join();
        assertNull(expanded.get(Long.class, true));
        assertSame(a, expanded.get(String.class, false));
    }

    @Test
    void repeatedClassStillCallsListenersBeforeAndAfterPublication() throws Exception {
        List<String> calls = new ArrayList<>();
        Routed routed = dispatcher(calls);
        for (int pass = 0; pass < 2; pass++) {
            calls.clear();
            routed.invoke(new Tick("a"));
            Tick cancelled = new Tick("b");
            cancelled.setCanceled(true);
            routed.invoke(cancelled);
            routed.invoke(new Tick("c"));
            assertEquals(List.of("first", "last", "first", "first", "last"), calls);
            routed.compilePending();
        }
    }

    @Test
    void identicalMasksAcrossPassesReuseCodeWithinOnePlanOnly() throws Exception {
        List<String> calls = new ArrayList<>();
        Routed original = dispatcher(calls);
        int reused = FastBus.reusedRoutes;
        for (Object key : List.of("a", new Object(), 10)) {
            original.invoke(new Tick(key));
            original.compilePending();
        }
        assertEquals(reused + 1, FastBus.reusedRoutes);
        assertEquals(List.of("first", "last", "first", "last", "first", "number", "last"), calls);
        calls.clear();
        Tick cancelled = new Tick(new Object());
        cancelled.setCanceled(true);
        original.invoke(cancelled);
        original.invoke(new Tick(2));
        assertEquals(List.of("first", "first", "number", "last"), calls);
        List<String> second = new ArrayList<>();
        Routed replacement = dispatcher(second);
        replacement.invoke(new Tick("b"));
        replacement.compilePending();
        replacement.invoke(new Tick("c"));
        assertEquals(List.of("first", "last", "first", "last"), second);
        assertEquals(reused + 1, FastBus.reusedRoutes);
    }
}
