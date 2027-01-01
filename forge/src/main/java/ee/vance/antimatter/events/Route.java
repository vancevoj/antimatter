package ee.vance.antimatter.events;

import net.minecraftforge.eventbus.ASMEventHandler;
import net.minecraftforge.eventbus.EventBus;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.IEventListener;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** A shortcut only for guards proved to return without side effects, on one final event field. */
final class Route {
    private static final int LIMIT = 32;
    private final Selector selector;
    private final List<Compiler.Step> steps;
    private final GuardAnalysis.Result[] proofs;
    private final Map<Object, IEventListener> calls = new IdentityHashMap<>();
    private final boolean byClass;
    private final ForgeEvents.Batch batch;

    private Route(Selector selector, List<Compiler.Step> steps, GuardAnalysis.Result[] proofs,
                  boolean byClass, ForgeEvents.Batch batch) {
        this.selector = selector;
        this.steps = steps;
        this.proofs = proofs;
        this.byClass = byClass;
        this.batch = batch;
    }

    @SuppressWarnings("unchecked")
    static Route find(EventBus bus, Class<?> type, List<Compiler.Step> steps, ForgeEvents.Batch batch) {
        try {
            Map<IEventListener, Integer> wanted = new IdentityHashMap<>();
            Field filter = ForgeEvents.field(ASMEventHandler.class, "filter");
            for (Compiler.Step step : steps) {
                IEventListener l = batch.listeners[step.index()];
                if (l.getClass() == ASMEventHandler.class && filter.get(l) == null) wanted.put(l, step.index());
            }
            if (wanted.isEmpty()) return null;
            Field readable = ForgeEvents.field(ASMEventHandler.class, "readable");
            Map<Class<?>, Method[]> declared = new IdentityHashMap<>();
            Map<Object, List<IEventListener>> all = (Map<Object, List<IEventListener>>)
                    ForgeEvents.field(EventBus.class, "listeners").get(bus);
            Selector selector = null;
            boolean byClass = true;
            GuardAnalysis.Result[] proofs = new GuardAnalysis.Result[batch.listeners.length];
            for (var entry : all.entrySet()) {
                List<IEventListener> listeners;
                synchronized (entry.getValue()) {
                    listeners = new ArrayList<>(entry.getValue());
                }
                for (IEventListener l : listeners) {
                    Integer index = wanted.get(l);
                    if (index == null) continue;
                    Method m = method(entry.getKey(), (String) readable.get(l), declared);
                    if (m == null) continue;
                    GuardAnalysis.Result proof = Proofs.prove(type, m);
                    if (proof == null || !proof.skipsSome()) continue;
                    if (selector == null) selector = Selector.of(proof.selector());
                    if (selector == null || !selector.field.equals(proof.selector())) continue;
                    proofs[index] = proof;
                    byClass &= proof.byClass();
                }
            }
            return selector == null ? null : new Route(selector, steps, proofs, byClass, batch);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    synchronized IEventListener choose(Event event) {
        try {
            Object value = selector.get(event);
            Object key = byClass && value != null ? value.getClass() : value;
            IEventListener known = calls.get(key);
            if (known != null) return known;
            // Never retain a transient entity or world as a cache key.
            if (calls.size() >= LIMIT || !byClass && key != null && !(key instanceof Enum<?> ||
                    key instanceof String || key.getClass().getName().equals("net.minecraft.resources.ResourceLocation") ||
                    key.getClass().getName().equals("net.minecraftforge.client.event.RenderLevelStageEvent$Stage") ||
                    key.getClass().getName().equals("net.minecraftforge.client.gui.overlay.NamedGuiOverlay"))) {
                return batch.compiled;
            }
            List<Compiler.Step> matching = new ArrayList<>();
            for (var step : steps) {
                var proof = proofs[step.index()];
                if (proof == null || proof.acts(value)) matching.add(step);
            }
            var dispatch = matching.size() == steps.size() ? batch.compiled
                    : Compiler.compile(matching, event.getClass().getName(), batch);
            calls.put(key, dispatch);
            return dispatch;
        } catch (Throwable unsupported) {
            return batch.compiled;
        }
    }

    private static Method method(Object target, String readable, Map<Class<?>, Method[]> declared) {
        int sp = readable.lastIndexOf(' ');
        int paren = readable.indexOf('(', sp);
        if (sp < 0 || paren < 0) {
            return null;
        }
        String name = readable.substring(sp + 1, paren);
        String desc = readable.substring(paren);
        if (target instanceof Method m) {
            return m.getName().equals(name) && org.objectweb.asm.Type.getMethodDescriptor(m).equals(desc) ? m : null;
        }
        Class<?> c = target instanceof Class<?> k ? k : target.getClass();
        Method found = null;
        for (Method m : declared.computeIfAbsent(c, Class::getDeclaredMethods)) {
            if (m.getName().equals(name) && org.objectweb.asm.Type.getMethodDescriptor(m).equals(desc)) {
                if (found != null) {
                    return null;
                }
                found = m;
            }
        }
        return found;
    }
}
