package ee.vance.antimatter.events;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.neoforged.bus.api.EventListener;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Compiled event dispatch for NeoForge's game bus.
 *
 * <p>NeoForge posts an event by looping over a flat listener array and calling each listener through one megamorphic
 * call site; for cancellable events every {@code @SubscribeEvent} listener also reads {@code receiveCanceled} from its
 * annotation through a reflection proxy on every call. In a big pack that loop runs tens of thousands of times a frame.
 *
 * <p>A low priority thread watches the bus's listener lists. Each list's array is first swapped for a one-element
 * array holding a counting wrapper (same calls, same order). Once a list is hot, it gets a generated dispatcher
 * ({@link Compiler}): one constant call site per listener, the cancel check resolved once. With {@code events.route}
 * it also gets routing by proof ({@link GuardAnalysis}): listeners whose bytecode provably returns at once unless
 * the event's key (render stage, GUI layer name, entity class...) matches are only called for matching keys.
 *
 * <p>Exactness: the same listeners run in the same order on the same event object, the cancel check happens at the
 * same point, and an exception leaves the same way (the bus still logs it and rethrows). A listener the analysis
 * cannot prove gets every event. The bus stays the owner of its arrays: any registration or unregistration makes it
 * rebuild a fresh array on the next post (our swap only ever replaces the array it read, by compare and set), and the
 * thread wraps the new one again. Switching a feature off restores every original array.
 */
public final class FastBus {
    /** Posts per poll period that make a list worth compiling (8 per 500 ms: tick events at 20 Hz qualify). */
    static final int HOT = 8;
    static final long PERIOD_MS = 500;
    private static volatile Bus bus;
    /** Lists we own right now: event class to what we installed and what it replaced. */
    private static final Map<Class<?>, Installed> INSTALLED = new ConcurrentHashMap<>();
    private static final Map<Object, Object> PROOFS = new ConcurrentHashMap<>();
    private static final Object NONE = new Object();
    static volatile int scans;
    static volatile int reusedRoutes;
    static volatile int compiledLists;
    static volatile int routedLists;
    static volatile int compiledListeners;
    static volatile int provenListeners;
    static volatile int routeKeys;
    static volatile int rewraps;

    private record Installed(Object list, EventListener[] original, EventListener[] ours, EventListener head) {
    }

    private FastBus() {
    }

    public static void init() {
        if (!Feature.EVENTS_COMPILED.on()) {
            return;
        }
        Thread t = new Thread(FastBus::loop, "Antimatter event dispatch");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private static void loop() {
        try {
            bus = new Bus(NeoForge.EVENT_BUS);
        } catch (Throwable t) {
            Guard.disable(Feature.EVENTS_COMPILED, "unknown event bus layout (" + t + ")");
            return;
        }
        while (true) {
            try {
                Thread.sleep(PERIOD_MS);
                synchronized (FastBus.class) {
                    if (Feature.EVENTS_COMPILED.on()) {
                        if (parked) {
                            park(false);
                        }
                        poll();
                    } else if (!parked && !INSTALLED.isEmpty()) {
                        park(true);
                    }
                }
            } catch (InterruptedException e) {
                return;
            } catch (Throwable t) {
                Guard.fail(Feature.EVENTS_COMPILED, t);
                restoreAll();
            }
        }
    }

    /** The bus runs its own arrays while parked (the feature switched off); what was built is kept for switching back. */
    private static volatile boolean parked;

    /**
     * Puts the bus's own arrays back (true) or ours again (false), by compare and set: an array the bus rebuilt in
     * between is left alone and wrapped afresh by the next poll.
     */
    static synchronized void park(boolean park) {
        Bus b = bus;
        if (b == null) {
            return;
        }
        for (Installed in : INSTALLED.values()) {
            try {
                if (park) {
                    b.array(in.list).compareAndSet(in.ours, in.original);
                } else {
                    b.array(in.list).compareAndSet(in.original, in.ours);
                }
            } catch (Throwable ignored) {
            }
        }
        parked = park;
    }

    /** Tests and benches: work on another bus than NeoForge's game bus. */
    static void useBus(net.neoforged.bus.api.IEventBus b) throws ReflectiveOperationException {
        bus = new Bus(b);
    }

    /** One pass over every listener list. */
    static synchronized void poll() throws ReflectiveOperationException {
        Bus b = bus;
        Scan scan = null;
        for (Map.Entry<Class<?>, Object> en : b.lists().entrySet()) {
            Class<?> type = en.getKey();
            Object list = en.getValue();
            AtomicReference<EventListener[]> ref = b.array(list);
            EventListener[] now = ref.get();
            Installed in = INSTALLED.get(type);
            if (in != null && now == in.ours) {
                if (in.head instanceof Head h) {
                    try {
                        if (!h.done() && h.takeCount() >= HOT) {
                            if (scan == null) scan = new Scan(b);
                            EventListener head = build(type, in.original, scan);
                            if (head == null) {
                                h.markDone();
                            } else {
                                EventListener[] ours = {head};
                                if (ref.compareAndSet(now, ours)) {
                                    INSTALLED.put(type, new Installed(list, in.original, ours, head));
                                }
                            }
                        } else {
                            h.compilePending();
                        }
                    } catch (Throwable t) {
                        // this list keeps what it has (counting, or the full compiled list); the others go on
                        h.markDone();
                        log("left " + type.getName() + " as it is: " + t);
                    }
                }
                continue;
            }
            if (in != null) {
                INSTALLED.remove(type);
                rewraps++;
            }
            // a fresh array from the bus (first post, or a rebuild after a registration); wrap it once it is stable
            if (now == null || now.length == 0 || b.rebuildPending(list)) {
                continue;
            }
            EventListener head = (EventListener) Hidden.create(Counting.class, MethodType.methodType(void.class, EventListener[].class), (Object) now);
            EventListener[] ours = {head};
            if (ref.compareAndSet(now, ours)) {
                INSTALLED.put(type, new Installed(list, now, ours, head));
            }
        }
    }

    /** Puts back every original array and forgets them (a failure). */
    static synchronized void restoreAll() {
        Bus b = bus;
        for (Map.Entry<Class<?>, Installed> en : INSTALLED.entrySet()) {
            try {
                b.array(en.getValue().list).compareAndSet(en.getValue().ours, en.getValue().original);
            } catch (Throwable ignored) {
            }
        }
        INSTALLED.clear();
    }

    /** The dispatcher for a hot list: compiled, or routed when proofs allow. */
    static EventListener build(Class<?> type, EventListener[] original) throws ReflectiveOperationException {
        return build(type, original, new Scan(bus));
    }

    private static EventListener build(Class<?> type, EventListener[] original, Scan scan) throws ReflectiveOperationException {
        Plan plan = plan(type, original, scan);
        if (plan == null) {
            return null;
        }
        EventListener all = Compiler.compile(plan.steps, listing("Antimatter compiled dispatch of " + type.getName(), original));
        compiledLists++;
        compiledListeners += plan.steps.size();
        if (plan.selector != null) {
            routedLists++;
            return (EventListener) Hidden.create(Routed.class, MethodType.methodType(void.class, Plan.class, EventListener.class), plan, all);
        }
        return all;
    }

    /**
     * What a dispatcher prints when the bus reports a listener's exception: the listeners it calls, in order, as the
     * bus would have listed them itself.
     */
    static String listing(String head, EventListener[] listeners) {
        StringBuilder sb = new StringBuilder(head).append(" (the same ").append(listeners.length).append(" listeners in order):");
        for (int i = 0; i < listeners.length; i++) {
            sb.append("\n\t\t").append(i).append(": ").append(listeners[i]);
        }
        return sb.toString();
    }

    static String label(Class<?> type, int n, String key) {
        return "Antimatter compiled dispatch of " + type.getName() + " (" + n + " listeners, key " + key + ")";
    }

    /** Everything known about one list: the calls in order, and the proofs for routing. */
    public static final class Plan {
        public final Class<?> type;
        public final EventListener[] original;
        final List<Compiler.Step> steps;
        /** Per step: the proof, or null (always called). */
        public final GuardAnalysis.Result[] proofs;
        /** The key all routed proofs read, or null when the list is not routed. */
        public final Selector selector;
        /** Per step (same index as {@link #original}): the @SubscribeEvent method, or null for lambdas. */
        public final Method[] methods;

        Plan(Class<?> type, EventListener[] original, List<Compiler.Step> steps, GuardAnalysis.Result[] proofs, Selector selector, Method[] methods) {
            this.type = type;
            this.original = original;
            this.steps = steps;
            this.proofs = proofs;
            this.selector = selector;
            this.methods = methods;
        }

        /** Steps admitted for a key (all of them when not routed). */
        public boolean[] admitted(Object key) {
            boolean[] out = new boolean[steps.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = selector == null || proofs[i] == null || proofs[i].acts(key);
            }
            return out;
        }
    }

    static Plan plan(Class<?> type, EventListener[] original, Scan scan) throws ReflectiveOperationException {
        Bus b = scan.source;
        boolean cancellable = ICancellableEvent.class.isAssignableFrom(type);
        List<Compiler.Step> steps = new ArrayList<>(original.length);
        List<Method> ms = new ArrayList<>(original.length);
        boolean inspect = Feature.EVENTS_ROUTE.on();
        for (EventListener l : original) {
            Method m = null;
            if (b.subClass.isInstance(l)) {
                boolean rc = b.receiveCanceled(l);
                if (!rc && !cancellable) {
                    return null;
                }
                EventListener h = b.handler(l);
                if (h == null) {
                    return null;
                }
                steps.add(new Compiler.Step(Compiler.Kind.LISTENER, h, null, !rc));
                if (inspect) m = scan.lookup(l);
            } else if (l.getClass() == b.predicateClass) {
                steps.add(new Compiler.Step(Compiler.Kind.PREDICATE, b.predicate(l), b.consumer(l), false));
            } else if (l.getClass() == b.consumerClass) {
                steps.add(new Compiler.Step(Compiler.Kind.CONSUMER, b.consumer(l), null, false));
            } else {
                steps.add(new Compiler.Step(Compiler.Kind.LISTENER, l, null, false));
                if (inspect && l.getClass().getName().startsWith("net.neoforged.bus.EventListenerFactory$")) {
                    m = scan.lookup(l);
                }
            }
            ms.add(m);
        }
        GuardAnalysis.Result[] proofs = new GuardAnalysis.Result[steps.size()];
        Selector selector = null;
        if (Feature.EVENTS_ROUTE.on()) {
            Map<Object, Integer> votes = new HashMap<>();
            for (int i = 0; i < proofs.length; i++) {
                if (ms.get(i) != null) {
                    proofs[i] = proof(type, ms.get(i));
                    if (proofs[i] != null) {
                        votes.merge(proofs[i].selector(), 1, Integer::sum);
                    }
                }
            }
            Object best = null;
            int n = 0;
            for (Map.Entry<Object, Integer> v : votes.entrySet()) {
                if (v.getValue() > n) {
                    best = v.getKey();
                    n = v.getValue();
                }
            }
            if (best != null && n >= 2) {
                selector = Selector.of(best);
            }
            int proven = 0;
            for (int i = 0; i < proofs.length; i++) {
                if (proofs[i] != null && (selector == null || !proofs[i].selector().equals(best))) {
                    proofs[i] = null;
                }
                if (proofs[i] != null) {
                    proven++;
                }
            }
            if (selector == null) {
                proven = 0;
            }
            provenListeners += proven;
        }
        return new Plan(type, original, steps, proofs, selector, ms.toArray(new Method[0]));
    }

    /**
     * One lazy identity map per poll, used only to find candidates for guard proofs. The live array
     * supplies every actual call. A new listener missing from this pass gets no proof and always runs.
     * Never carry the map into a later poll, even if a replacement keeps the same registration count.
     */
    static final class Scan {
        final Bus source;
        private Map<EventListener, Method> known;

        Scan(Bus source) {
            this.source = source;
        }

        Method lookup(EventListener listener) throws ReflectiveOperationException {
            if (known == null) {
                known = source.methods();
                scans++;
            }
            return known.get(listener);
        }
    }

    static GuardAnalysis.Result proof(Class<?> type, Method m) {
        List<Object> key = List.of(type, m);
        Object r = PROOFS.computeIfAbsent(key, k -> {
            GuardAnalysis.Result res = Proofs.prove(type, m);
            return res == null ? NONE : res;
        });
        return r == NONE ? null : (GuardAnalysis.Result) r;
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        if (!Feature.EVENTS_COMPILED.on()) {
            out.add("events: compiled dispatch off" + (Guard.failed(Feature.EVENTS_COMPILED) ? " (failed, see log)" : ""));
            return out;
        }
        out.add(String.format(Locale.ROOT, "events: %d lists watched, %d compiled (%d listeners), %d routed (%d listeners proven, %d keys), %d rewraps",
                INSTALLED.size(), compiledLists, compiledListeners, routedLists, provenListeners, routeKeys, rewraps));
        out.add("Event compiler used " + scans + " registration scans and reused " + reusedRoutes + " route dispatchers");
        return out;
    }

    static void log(String s) {
        Log.info("events: " + s);
    }

    /** Keep a decision about a listener list only as long as its original registrations survive. */
    public static final class Registrations {
        private final Class<?> type;
        private final Bus source;
        private final Object list;
        private final AtomicReference<EventListener[]> installed;
        private final EventListener[] original;

        private Registrations(Class<?> type, Bus source) throws ReflectiveOperationException {
            this.type = type;
            this.source = source;
            list = source.lists().get(type);
            installed = source.array(list);
            original = current();
        }

        private EventListener[] current() throws IllegalAccessException {
            if (bus != source || source.rebuildPending(list)) return null;
            EventListener[] actual = installed.get();
            Installed in = INSTALLED.get(type);
            if (in != null && actual == in.ours) return in.original;
            if (actual != null && actual.length == 1 && actual[0] instanceof Head) return null;
            return actual;
        }

        public List<EventListener> listeners() {
            return List.of(original);
        }

        public boolean unchanged() {
            try {
                return original != null && original == current();
            } catch (Throwable unavailable) {
                return false;
            }
        }
    }

    public static synchronized Registrations registrations(Class<?> type) {
        if (bus == null) return null;
        try {
            Registrations result = new Registrations(type, bus);
            return result.unchanged() ? result : null;
        } catch (Throwable unavailable) {
            return null;
        }
    }

    /** Listener lists by event class, resolved once (the bus makes a list when its class is first posted). */
    private static final Map<Class<?>, Object> SILENT_LISTS = new ConcurrentHashMap<>();

    /**
     * Whether posting this exact event class now would call no listener at all (its own, its parents' or ours): false
     * whenever that is not known for certain (no bus access, the class never posted yet, a rebuild pending).
     */
    public static boolean silent(Class<?> eventClass) {
        Bus b = bus;
        if (b == null) {
            return false;
        }
        try {
            Object list = SILENT_LISTS.get(eventClass);
            if (list == null) {
                list = b.lists().get(eventClass);
                if (list == null) {
                    return false;
                }
                SILENT_LISTS.put(eventClass, list);
            }
            if (b.rebuildPending(list)) {
                return false;
            }
            EventListener[] arr = b.array(list).get();
            if (arr == null) {
                return false;
            }
            if (arr.length == 0) {
                return true;
            }
            Installed in = INSTALLED.get(eventClass);
            return in != null && arr == in.ours && in.original.length == 0;
        } catch (Throwable t) {
            return false;
        }
    }
}
