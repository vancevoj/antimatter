package ee.vance.antimatter.join;

import java.util.AbstractMap;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A section's original layer collector waits for a nonempty mesh task or explicit lookup.
 * Publish the complete, tagged map to workers in one write. Construction and close run on the owner thread.
 */
public final class LayerMap<K, V> extends AbstractMap<K, V> {
    public static final class Counts {
        public int reserved;
        public int activated;
        public int discarded;
    }

    private final Counts counts;
    private final Thread owner = Thread.currentThread();
    private final Function<Runnable, CompletableFuture<Void>> handoff;
    private final Consumer<V> close;
    private Supplier<Map<K, V>> factory;
    private volatile Map<K, V> ready;
    private boolean released;

    public LayerMap(Counts counts, Supplier<Map<K, V>> factory, Function<Runnable, CompletableFuture<Void>> handoff, Consumer<V> close) {
        this.counts = counts;
        this.factory = factory;
        this.handoff = handoff;
        this.close = close;
        counts.reserved++;
    }

    public boolean belongsTo(Counts view) {
        return counts == view;
    }

    public boolean pending() {
        return ready == null;
    }

    public void prepare() {
        if (ready != null) {
            return;
        }
        if (Thread.currentThread() != owner) {
            // Unknown worker. Never cancel the render-thread job or wait forever for a caller holding a lock.
            await(handoff.apply(this::prepare), 10, TimeUnit.SECONDS);
            return;
        }
        Map<K, V> made = factory.get();
        if (released) {
            // An unexpected lookup after release still sees the same closed objects as an eager map.
            made.values().forEach(close);
        } else {
            counts.activated++;
        }
        factory = null;
        ready = made;
    }

    static void await(CompletableFuture<Void> task, long limit, TimeUnit unit) {
        try {
            task.get(limit, unit);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Worker interrupted waiting for render thread section buffers", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("The render thread could not create section buffers", e.getCause());
        } catch (TimeoutException e) {
            throw new IllegalStateException("A mod requested section buffers from a worker while the render thread "
                    + "could not respond. Disable join.sectionBuffers and restart Minecraft.", e);
        }
    }

    /** The original release loop closes every materialized buffer. No constructor is needed to release an empty slot. */
    public Collection<V> forRelease() {
        Map<K, V> found = ready;
        if (!released) {
            released = true;
            if (found == null) {
                counts.discarded++;
            }
        }
        return found == null ? List.of() : found.values();
    }

    @Override
    public V get(Object key) {
        Map<K, V> found = ready;
        if (found == null) {
            prepare();
            found = ready;
        }
        return found.get(key);
    }

    @Override
    public V put(K key, V value) {
        prepare();
        return ready.put(key, value);
    }

    @Override
    public Set<Entry<K, V>> entrySet() {
        prepare();
        return ready.entrySet();
    }
}
