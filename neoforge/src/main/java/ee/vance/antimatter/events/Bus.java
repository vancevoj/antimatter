package ee.vance.antimatter.events;

import net.neoforged.bus.api.EventListener;
import net.neoforged.bus.api.IEventBus;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Reflective access to NeoForge's event bus (bus 8, an open module): its listener lists, the flat listener array each
 * one hands to {@code EventBus.post}, and what each listener object wraps. Every lookup is resolved once; any failure
 * means "not this bus version" and the feature stays off.
 */
final class Bus {
    final IEventBus bus;
    private final Object lists;
    private final Method readMap;
    private final Field listenersMap;
    private final Field llArray;
    private final Field llRebuild;
    private final Field subHandler;
    private final Field subInfo;
    private final Field subReadable;
    private final Field consumer;
    private final Field predicate;
    final Class<?> subClass;
    final Class<?> consumerClass;
    final Class<?> predicateClass;

    Bus(IEventBus bus) throws ReflectiveOperationException {
        this.bus = bus;
        Class<?> eb = Class.forName("net.neoforged.bus.EventBus", false, bus.getClass().getClassLoader());
        if (!eb.isInstance(bus)) {
            throw new IllegalStateException("not a net.neoforged.bus.EventBus: " + bus.getClass().getName());
        }
        ClassLoader cl = eb.getClassLoader();
        Field f = eb.getDeclaredField("listenerLists");
        f.setAccessible(true);
        lists = f.get(bus);
        readMap = lists.getClass().getDeclaredMethod("getReadMap");
        readMap.setAccessible(true);
        listenersMap = eb.getDeclaredField("listeners");
        listenersMap.setAccessible(true);
        Class<?> ll = Class.forName("net.neoforged.bus.ListenerList", false, cl);
        llArray = ll.getDeclaredField("listeners");
        llArray.setAccessible(true);
        llRebuild = ll.getDeclaredField("rebuild");
        llRebuild.setAccessible(true);
        subClass = Class.forName("net.neoforged.bus.SubscribeEventListener", false, cl);
        subHandler = subClass.getDeclaredField("handler");
        subHandler.setAccessible(true);
        subInfo = subClass.getDeclaredField("subInfo");
        subInfo.setAccessible(true);
        subReadable = subClass.getDeclaredField("readable");
        subReadable.setAccessible(true);
        consumerClass = Class.forName("net.neoforged.bus.ConsumerEventHandler", false, cl);
        consumer = consumerClass.getDeclaredField("consumer");
        consumer.setAccessible(true);
        predicateClass = Class.forName("net.neoforged.bus.ConsumerEventHandler$WithPredicate", false, cl);
        predicate = predicateClass.getDeclaredField("predicate");
        predicate.setAccessible(true);
        if (llArray.getType() != AtomicReference.class || llRebuild.getType() != boolean.class) {
            throw new IllegalStateException("unknown ListenerList layout");
        }
    }

    /** Every (posted event class, listener list) pair the bus has made so far. */
    @SuppressWarnings("unchecked")
    Map<Class<?>, Object> lists() throws ReflectiveOperationException {
        return (Map<Class<?>, Object>) readMap.invoke(lists);
    }

    @SuppressWarnings("unchecked")
    AtomicReference<EventListener[]> array(Object list) throws IllegalAccessException {
        return (AtomicReference<EventListener[]>) llArray.get(list);
    }

    boolean rebuildPending(Object list) throws IllegalAccessException {
        return llRebuild.getBoolean(list);
    }

    EventListener handler(EventListener sub) throws IllegalAccessException {
        return (EventListener) subHandler.get(sub);
    }

    boolean receiveCanceled(EventListener sub) throws IllegalAccessException {
        return ((net.neoforged.bus.api.SubscribeEvent) subInfo.get(sub)).receiveCanceled();
    }

    @SuppressWarnings("unchecked")
    Consumer<Object> consumer(EventListener l) throws IllegalAccessException {
        return (Consumer<Object>) consumer.get(l);
    }

    @SuppressWarnings("unchecked")
    Predicate<Object> predicate(EventListener l) throws IllegalAccessException {
        return (Predicate<Object>) predicate.get(l);
    }

    /**
     * The method behind each @SubscribeEvent listener, keyed by both the SubscribeEventListener and the generated
     * listener it wraps (non-cancellable events post the generated one directly).
     */
    @SuppressWarnings("unchecked")
    Map<EventListener, Method> methods() throws ReflectiveOperationException {
        Map<EventListener, Method> out = new IdentityHashMap<>();
        Map<Class<?>, Method[]> declared = new IdentityHashMap<>();
        Map<Object, List<EventListener>> all = (Map<Object, List<EventListener>>) listenersMap.get(bus);
        for (Map.Entry<Object, List<EventListener>> e : all.entrySet()) {
            Object target = e.getKey();
            List<EventListener> ls;
            synchronized (e.getValue()) {
                ls = new ArrayList<>(e.getValue());
            }
            for (EventListener l : ls) {
                if (!subClass.isInstance(l)) {
                    continue;
                }
                Method m = method(target, (String) subReadable.get(l), declared);
                if (m != null) {
                    out.put(l, m);
                    out.put(handler(l), m);
                }
            }
        }
        return out;
    }

    /** readable is "@SubscribeEvent: " + target + " " + name + descriptor. */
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
