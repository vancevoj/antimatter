package ee.vance.antimatter.boot;

import ee.vance.antimatter.events.FastBus;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Who listens to an event on a NeoForge bus, down to the class and method a proof step can read: {@code @SubscribeEvent}
 * methods by name, lambdas and method references by the class that made them (all of its methods are then read).
 */
public final class BusListeners {
    /** Only stock world renderers and known or passive stage listeners. */
    public static FastBus.Registrations standardWorldStages() {
        if (ee.vance.antimatter.core.ForeignPatches.touching(
                "net.minecraft.client.renderer.LevelRenderer", "renderLevel") != null) return null;
        // A custom renderer may bypass the game's draw calls entirely.
        for (var id : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.keySet())
            if (!id.getNamespace().equals("minecraft")) return null;
        for (var id : net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.keySet())
            if (!id.getNamespace().equals("minecraft")) return null;
        return worldStages();
    }

    /** Inspect the original listeners even when the dispatch compiler has wrapped them. */
    public static FastBus.Registrations worldStages() {
        Class<?> event = net.neoforged.neoforge.client.event.RenderLevelStageEvent.class;
        try {
            if (of(event) == null) return null;
            FastBus.Registrations registrations = FastBus.registrations(event);
            if (registrations == null) return null;
            for (Object listener : registrations.listeners()) {
                Target t = target(listener);
                if (t == null || !tracked(t) && !StageObserver.check(t)) return null;
            }
            return registrations.unchanged() ? registrations : null;
        } finally {
            WRAPPERS.remove();
            KEYS.remove();
        }
    }

    private static boolean tracked(Target t) {
        // Replay explicitly interrupts. Both stock debug renderers draw through
        // the ordinary line buffer, covered by the game's draw-elements hook.
        return t.internalName.equals("ee/vance/antimatter/replay/ReplayClient")
                || "onRenderLevelStage".equals(t.method)
                && (t.internalName.equals("net/neoforged/neoforge/client/ParticleBoundsDebugRenderer")
                || t.internalName.equals("net/neoforged/neoforge/client/BlockEntityRenderBoundsDebugRenderer"));
    }

    /** A listener's code: a class (internal name) and a method name, or null for the whole class. */
    record Target(String internalName, String method) {
        String describe() {
            return internalName.replace('/', '.') + (method == null ? "" : "." + method);
        }
    }

    private BusListeners() {
    }

    /** Listeners of this event on the game bus, or null when the bus cannot be read. */
    static List<Object> of(Class<?> event) {
        return of(NeoForge.EVENT_BUS, event);
    }

    static List<Object> of(IEventBus bus, Class<?> event) {
        try {
            Method m = bus.getClass().getDeclaredMethod("getListenerList", Class.class);
            m.setAccessible(true);
            Object list = m.invoke(bus, event);
            Object[] arr = (Object[]) list.getClass().getMethod("getListeners").invoke(list);
            List<Object> out = new ArrayList<>();
            for (Object o : arr) {
                out.add(o);
            }
            KEYS.set(keys(bus));
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static final ThreadLocal<Map<Object, Object>> KEYS = new ThreadLocal<>();
    private static final ThreadLocal<Map<Object, Object>> WRAPPERS = new ThreadLocal<>();

    /** The object each listener was registered with (a class for static subscribers, the instance or the lambda). */
    @SuppressWarnings("unchecked")
    private static Map<Object, Object> keys(IEventBus bus) throws Exception {
        Field f = bus.getClass().getDeclaredField("listeners");
        f.setAccessible(true);
        Map<Object, List<Object>> byKey = (Map<Object, List<Object>>) f.get(bus);
        Map<Object, Object> out = new IdentityHashMap<>();
        Map<Object, Object> wrappers = new IdentityHashMap<>();
        for (Map.Entry<Object, List<Object>> e : byKey.entrySet()) {
            for (Object l : e.getValue()) {
                out.put(l, e.getKey());
                // The bus hands out the unwrapped listener (the generated class) when no filter is needed: map it back
                // to the wrapper that knows the method.
                if (l instanceof net.neoforged.bus.IWrapperListener w) {
                    Object inner = w.getWithoutCheck();
                    if (inner != null && inner != l) {
                        wrappers.put(inner, l);
                    }
                }
            }
        }
        WRAPPERS.set(wrappers);
        return out;
    }

    static Target target(Object listener) {
        try {
            Map<Object, Object> wrappers = WRAPPERS.get();
            Object wrapper = wrappers == null ? null : wrappers.get(listener);
            if (wrapper != null) {
                listener = wrapper;
            }
            String cn = listener.getClass().getName();
            if (cn.equals("net.neoforged.bus.SubscribeEventListener")) {
                Field r = listener.getClass().getDeclaredField("readable");
                r.setAccessible(true);
                String readable = (String) r.get(listener);
                String last = readable.substring(readable.lastIndexOf(' ') + 1);
                String name = last.substring(0, last.indexOf('('));
                Map<Object, Object> keys = KEYS.get();
                Object key = keys == null ? null : keys.get(listener);
                if (key == null) {
                    return null;
                }
                Class<?> owner = key instanceof Class<?> c ? c : key.getClass();
                return new Target(owner.getName().replace('.', '/'), name);
            }
            Object consumer = field(listener, "consumer");
            if (consumer != null) {
                return ofObject(consumer, "accept");
            }
            return new Target(listener.getClass().getName().replace('.', '/'), "invoke");
        } catch (Throwable t) {
            return null;
        }
    }

    /** A handler object: its method in its own class, or for a lambda the class that made it (all of its methods). */
    static Target ofObject(Object o, String method) {
        String n = o.getClass().getName();
        int lambda = n.indexOf("$$Lambda");
        if (lambda > 0) {
            return new Target(n.substring(0, lambda).replace('.', '/'), null);
        }
        return new Target(n.replace('.', '/'), method);
    }

    private static Object field(Object o, String name) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }
}
