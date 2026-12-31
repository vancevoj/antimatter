package ee.vance.antimatter.events;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.GeneratedEventListener;
import net.neoforged.bus.api.EventListener;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Routing by proof: reads the event's key once, then runs the compiled dispatcher that holds only the listeners whose
 * proof says they can act for that key (plus every unproven one), in the original order. A key seen for the first
 * time runs the full dispatcher and is compiled in the background. Template: installed as a hidden class
 * ({@link Hidden}), so it never shows in the stack traces of the listeners it calls.
 */
final class Routed extends GeneratedEventListener implements Head {
    /** Keys per list (render stages, GUI layers, entity classes). Beyond it, new keys run the full dispatcher. */
    static final int CAP = 96;
    private static final Object NULL = new Object();
    final FastBus.Plan plan;
    final EventListener all;
    private final Selector selector;
    private final boolean byClass;
    private volatile Table table = new Table(16);
    private final ConcurrentLinkedQueue<Object[]> pending = new ConcurrentLinkedQueue<>();
    private final java.util.Set<Object> queued = ConcurrentHashMap.newKeySet();
    // Only the poller touches these. Keys discovered in different polls can select the same ordered
    // listeners. Reuse that hidden class until this exact listener array is replaced, never across plans.
    private final List<boolean[]> sets = new ArrayList<>();
    private final List<EventListener> made = new ArrayList<>();
    private volatile boolean done;

    Routed(FastBus.Plan plan, EventListener all) {
        this.plan = plan;
        this.all = all;
        this.selector = plan.selector;
        boolean bc = true;
        for (GuardAnalysis.Result r : plan.proofs) {
            if (r != null && !r.byClass()) {
                bc = false;
            }
        }
        this.byClass = bc;
    }

    @Override
    public void invoke(Event event) {
        if (!Feature.EVENTS_ROUTE.on()) {
            all.invoke(event);
            return;
        }
        Object k;
        try {
            k = selector.get(event);
        } catch (Throwable t) {
            Guard.fail(Feature.EVENTS_ROUTE, t);
            all.invoke(event);
            return;
        }
        Object ck = k == null ? NULL : byClass ? k.getClass() : k;
        Table current = table;
        EventListener d = current.get(ck, byClass);
        if (d == null) {
            d = all;
            // While a class waits for compilation, subsequent ticks still call every listener.
            if (current.size < CAP && current.pendingClass != ck && !done && queued.size() < CAP && queued.add(ck)) {
                pending.add(new Object[]{ck, k});
                if (byClass) current.pendingClass = ck;
            }
        }
        d.invoke(event);
    }

    @Override
    public void markDone() {
        done = true;
    }

    /** Poller thread: compiles the keys seen since the last pass. */
    @Override
    public void compilePending() throws ReflectiveOperationException {
        if (done || pending.isEmpty()) {
            return;
        }
        Table t = table;
        List<Object[]> add = new ArrayList<>();
        Object[] p;
        while ((p = pending.poll()) != null) {
            add.add(p);
        }
        Table n = t.copy(Math.max(16, Integer.highestOneBit((t.size + add.size()) * 2) * 2));
        for (Object[] e : add) {
            boolean[] adm = plan.admitted(e[1]);
            EventListener d = null;
            boolean full = true;
            for (boolean b : adm) {
                full &= b;
            }
            if (full) {
                d = all;
            }
            for (int i = 0; d == null && i < sets.size(); i++) {
                if (Arrays.equals(sets.get(i), adm)) {
                    d = made.get(i);
                    FastBus.reusedRoutes++;
                }
            }
            if (d == null) {
                List<Compiler.Step> s = new ArrayList<>();
                for (int i = 0; i < adm.length; i++) {
                    if (adm[i]) {
                        s.add(plan.steps.get(i));
                    }
                }
                d = Compiler.compile(s, FastBus.label(plan.type, s.size(), "route " + made.size()));
                sets.add(adm);
                made.add(d);
            }
            n.put(e[0], d);
            FastBus.routeKeys++;
        }
        table = n;
    }

    @Override
    public String toString() {
        return FastBus.listing("Antimatter routed dispatch (key " + selector + ") of " + plan.type.getName(), plan.original);
    }

    /** Entries are immutable once published. Hints belong to this table alone and never carry over on copy. */
    static final class Table {
        final Object[] keys;
        final EventListener[] vals;
        int size;
        private int recent;
        Object pendingClass;

        Table(int cap) {
            keys = new Object[cap];
            vals = new EventListener[cap];
        }

        EventListener get(Object k, boolean byClass) {
            // A slot from another posting thread is safe too. Read the index once and validate its
            // identity in these same immutable arrays before selecting the corresponding listener.
            if (byClass) {
                int slot = recent;
                if (keys[slot] == k) return vals[slot];
            }
            int m = keys.length - 1;
            int i = System.identityHashCode(k) & m;
            while (true) {
                Object o = keys[i];
                if (o == k) {
                    if (byClass) recent = i;
                    return vals[i];
                }
                if (o == null) {
                    return null;
                }
                i = (i + 1) & m;
            }
        }

        void put(Object k, EventListener v) {
            int m = keys.length - 1;
            int i = System.identityHashCode(k) & m;
            while (keys[i] != null && keys[i] != k) {
                i = (i + 1) & m;
            }
            if (keys[i] == null) {
                size++;
            }
            keys[i] = k;
            vals[i] = v;
        }

        Table copy(int cap) {
            Table t = new Table(Math.max(cap, keys.length));
            for (int i = 0; i < keys.length; i++) {
                if (keys[i] != null) {
                    t.put(keys[i], vals[i]);
                }
            }
            return t;
        }
    }
}
