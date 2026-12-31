package ee.vance.antimatter.light;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import it.unimi.dsi.fastutil.longs.Long2ObjectFunction;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import net.minecraft.world.level.chunk.DataLayer;

import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.LongFunction;

/**
 * light.snapshots: cheap published light maps.
 *
 * <p>Vanilla publishes a light layer's sections by cloning the storage's whole section map at the end of every light
 * run that changed something ({@code LayerLightSectionStorage.swapSectionMap}). The map holds every lit section in
 * range: a 32k slot table on a client at render distance 12 (0.4 MB per clone), a 131k one on its server (1.5 MB per
 * clone, arrays big enough to be humongous for G1). Flying, that is 4 to 25 MB/s of garbage for light alone.
 *
 * <p>Here the storage's working map ({@link Journal}) records which sections changed since its last full copy, and a
 * published map ({@link Snapshot}) is that full copy plus a small frozen table of the changes. For every section a
 * snapshot answers exactly what a vanilla clone taken at the same moment answers (same layer object, same absence).
 * The full copy is renewed once the change tables would cost more than it, or hold more than {@link #MAX_CHANGES}
 * sections (bounds the replaced layers the old copy keeps alive).
 *
 * <p>Only {@code get} and {@code containsKey} (all vanilla and Antimatter read on a published map) take the fast path;
 * any other call on a snapshot first builds a plain copy and answers from it, so nothing can see a partial map.
 */
public final class LightMaps {
    /** Changed sections a published map may carry before the full copy is renewed. */
    static final int MAX_CHANGES = 1024;
    /** A section removed since the full copy (never handed out). */
    static final DataLayer GONE = new DataLayer();

    private LightMaps() {
    }

    /** The working map a storage should use in place of the fresh map vanilla made, or that map itself. */
    public static Long2ObjectOpenHashMap<DataLayer> working(Long2ObjectOpenHashMap<DataLayer> fresh) {
        if (fresh != null && fresh.getClass() == Long2ObjectOpenHashMap.class && fresh.isEmpty() && Feature.LIGHT_SNAPSHOTS.on()) {
            return new Journal();
        }
        return fresh;
    }

    /**
     * A plain, never changed copy of a map's tables. Typed on Object, so the copied value table (an Object[] made by
     * fastutil) goes in as it is.
     */
    static final class Frozen extends Long2ObjectOpenHashMap<Object> {
        Frozen(long[] key, Object[] value, int mask, int n, int maxFill, int size, boolean containsNullKey, float f) {
            super(0, f);
            this.key = key;
            this.value = value;
            this.mask = mask;
            this.n = n;
            this.maxFill = maxFill;
            this.size = size;
            this.containsNullKey = containsNullKey;
        }

        DataLayer layer(long k) {
            return (DataLayer) get(k);
        }

        /** Every entry into {@code out}, read straight from the tables (touches no lazy view of this map). */
        void copyInto(Long2ObjectOpenHashMap<DataLayer> out) {
            Object[] v = this.value;
            long[] k = this.key;
            if (this.containsNullKey) {
                out.put(k[this.n], (DataLayer) v[this.n]);
            }
            for (int i = this.n; i-- != 0; ) {
                if (k[i] != 0) {
                    out.put(k[i], (DataLayer) v[i]);
                }
            }
        }
    }

    /**
     * A storage's working map. Behaves exactly as the plain map (every read is the plain map's own code); writes also
     * note the section in the change table, and {@code clone} publishes a {@link Snapshot}.
     */
    public static final class Journal extends Long2ObjectOpenHashMap<DataLayer> {
        private Frozen base;
        private Long2ObjectOpenHashMap<DataLayer> changes = new Long2ObjectOpenHashMap<>();
        /** Change entries copied into snapshots since the last full copy. */
        private long spent;
        /** A write path the change table cannot follow was used: the next publish is a full copy. */
        private boolean untracked;
        /** A section was once put with no layer (the light engine never does): taking it out again looks like taking out nothing. */
        private boolean nulls;

        public Journal() {
            super();
        }

        private void note(long k) {
            DataLayer v = super.get(k);
            if (v != null) {
                this.changes.put(k, v);
            } else if (super.containsKey(k)) {
                this.untracked = this.nulls = true; // a null layer: not representable in the change table
            } else {
                this.changes.put(k, GONE);
            }
        }

        private Frozen fullCopy() {
            Object[] v = this.value;
            return new Frozen(this.key.clone(), v.clone(), this.mask, this.n, this.maxFill, this.size, this.containsNullKey, this.f);
        }

        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public Long2ObjectOpenHashMap<DataLayer> clone() {
            if (!Feature.LIGHT_SNAPSHOTS.on()) {
                this.base = null;
                return (Long2ObjectOpenHashMap) fullCopy();
            }
            try {
                int c = this.changes.size();
                if (this.base == null || this.untracked || c > MAX_CHANGES || this.spent + c > (this.n >> 1)) {
                    this.base = fullCopy();
                    if (c > 2 * MAX_CHANGES) this.changes = new Long2ObjectOpenHashMap<>();
                    else this.changes.clear();
                    this.spent = 0;
                    this.untracked = false;
                    return new Snapshot(this.base, null);
                }
                this.spent += c;
                return new Snapshot(this.base, c == 0 ? null : new Long2ObjectOpenHashMap<>(this.changes));
            } catch (Throwable t) {
                Guard.fail(Feature.LIGHT_SNAPSHOTS, t);
                this.base = null;
                return (Long2ObjectOpenHashMap) fullCopy();
            }
        }

        @Override
        public DataLayer put(long k, DataLayer v) {
            DataLayer old = super.put(k, v);
            if (v == null) {
                this.untracked = this.nulls = true;
            } else {
                this.changes.put(k, v);
            }
            return old;
        }

        @Override
        public DataLayer remove(long k) {
            DataLayer old = super.remove(k);
            if (old != null) {
                this.changes.put(k, GONE);
            } else if (this.nulls) {
                this.untracked = true;
            }
            return old;
        }

        @Override
        public boolean remove(long k, Object v) {
            boolean r = super.remove(k, v);
            if (r) {
                note(k);
            }
            return r;
        }

        @Override
        public DataLayer putIfAbsent(long k, DataLayer v) {
            DataLayer r = super.putIfAbsent(k, v);
            note(k);
            return r;
        }

        @Override
        public boolean replace(long k, DataLayer oldValue, DataLayer v) {
            boolean r = super.replace(k, oldValue, v);
            note(k);
            return r;
        }

        @Override
        public DataLayer replace(long k, DataLayer v) {
            DataLayer r = super.replace(k, v);
            note(k);
            return r;
        }

        @Override
        public DataLayer computeIfAbsent(long k, LongFunction<? extends DataLayer> f) {
            DataLayer r = super.computeIfAbsent(k, f);
            note(k);
            return r;
        }

        @Override
        public DataLayer computeIfAbsent(long k, Long2ObjectFunction<? extends DataLayer> f) {
            DataLayer r = super.computeIfAbsent(k, f);
            note(k);
            return r;
        }

        @Override
        public DataLayer computeIfPresent(long k, BiFunction<? super Long, ? super DataLayer, ? extends DataLayer> f) {
            DataLayer r = super.computeIfPresent(k, f);
            note(k);
            return r;
        }

        @Override
        public DataLayer compute(long k, BiFunction<? super Long, ? super DataLayer, ? extends DataLayer> f) {
            DataLayer r = super.compute(k, f);
            note(k);
            return r;
        }

        @Override
        public DataLayer merge(long k, DataLayer v, BiFunction<? super DataLayer, ? super DataLayer, ? extends DataLayer> f) {
            DataLayer r = super.merge(k, v, f);
            note(k);
            return r;
        }

        @Override
        public void putAll(Map<? extends Long, ? extends DataLayer> m) {
            this.untracked = true;
            super.putAll(m);
        }

        @Override
        public void clear() {
            this.untracked = true;
            super.clear();
        }

        @Override
        public void defaultReturnValue(DataLayer rv) {
            this.untracked = true;
            super.defaultReturnValue(rv);
        }

        // Views can change the map behind the change table's back: the next publish is a full copy.
        @Override
        public Long2ObjectMap.FastEntrySet<DataLayer> long2ObjectEntrySet() {
            this.untracked = true;
            return super.long2ObjectEntrySet();
        }

        @Override
        public LongSet keySet() {
            this.untracked = true;
            return super.keySet();
        }

        @Override
        public ObjectCollection<DataLayer> values() {
            this.untracked = true;
            return super.values();
        }
    }

    /**
     * A published map: a full copy plus the frozen changes since it. Read-only for vanilla; any call other than
     * {@code get} and {@code containsKey} is answered by a plain map built once from the two.
     */
    public static final class Snapshot extends Long2ObjectOpenHashMap<DataLayer> {
        private final Frozen base;
        /** Sections changed since the full copy (GONE: removed), or null. */
        private final Long2ObjectOpenHashMap<DataLayer> delta;
        private volatile Long2ObjectOpenHashMap<DataLayer> flat;

        Snapshot(Frozen base, Long2ObjectOpenHashMap<DataLayer> delta) {
            super(0);
            this.base = base;
            this.delta = delta;
        }

        @Override
        public DataLayer get(long k) {
            Long2ObjectOpenHashMap<DataLayer> f = this.flat;
            if (f != null) {
                return f.get(k);
            }
            if (this.delta != null) {
                DataLayer v = this.delta.get(k);
                if (v != null) {
                    return v == GONE ? null : v;
                }
            }
            return this.base.layer(k);
        }

        @Override
        public boolean containsKey(long k) {
            Long2ObjectOpenHashMap<DataLayer> f = this.flat;
            if (f != null) {
                return f.containsKey(k);
            }
            if (this.delta != null) {
                DataLayer v = this.delta.get(k);
                if (v != null) {
                    return v != GONE;
                }
            }
            return this.base.containsKey(k);
        }

        /** The same entries as one plain map, built on first need. */
        Long2ObjectOpenHashMap<DataLayer> flat() {
            Long2ObjectOpenHashMap<DataLayer> f = this.flat;
            if (f == null) {
                synchronized (this) {
                    f = this.flat;
                    if (f == null) {
                        f = new Long2ObjectOpenHashMap<>(this.base.size());
                        this.base.copyInto(f);
                        if (this.delta != null) {
                            for (var it = this.delta.long2ObjectEntrySet().fastIterator(); it.hasNext(); ) {
                                Long2ObjectMap.Entry<DataLayer> e = it.next();
                                if (e.getValue() == GONE) {
                                    f.remove(e.getLongKey());
                                } else {
                                    f.put(e.getLongKey(), e.getValue());
                                }
                            }
                        }
                        this.flat = f;
                    }
                }
            }
            return f;
        }

        // Everything else: the plain copy.
        @Override
        public void forEach(it.unimi.dsi.fastutil.longs.LongObjectBiConsumer<? super DataLayer> action) {
            flat().forEach(action);
        }

        @Override
        public DataLayer getOrDefault(long k, DataLayer d) {
            return flat().getOrDefault(k, d);
        }

        @Override
        public boolean containsValue(Object v) {
            return flat().containsValue(v);
        }

        @Override
        public int size() {
            return flat().size();
        }

        @Override
        public boolean isEmpty() {
            return flat().isEmpty();
        }

        @Override
        public Long2ObjectMap.FastEntrySet<DataLayer> long2ObjectEntrySet() {
            return flat().long2ObjectEntrySet();
        }

        @Override
        public LongSet keySet() {
            return flat().keySet();
        }

        @Override
        public ObjectCollection<DataLayer> values() {
            return flat().values();
        }

        @Override
        public DataLayer put(long k, DataLayer v) {
            return flat().put(k, v);
        }

        @Override
        public DataLayer remove(long k) {
            return flat().remove(k);
        }

        @Override
        public boolean remove(long k, Object v) {
            return flat().remove(k, v);
        }

        @Override
        public DataLayer putIfAbsent(long k, DataLayer v) {
            return flat().putIfAbsent(k, v);
        }

        @Override
        public boolean replace(long k, DataLayer oldValue, DataLayer v) {
            return flat().replace(k, oldValue, v);
        }

        @Override
        public DataLayer replace(long k, DataLayer v) {
            return flat().replace(k, v);
        }

        @Override
        public DataLayer computeIfAbsent(long k, LongFunction<? extends DataLayer> f) {
            return flat().computeIfAbsent(k, f);
        }

        @Override
        public DataLayer computeIfAbsent(long k, Long2ObjectFunction<? extends DataLayer> f) {
            return flat().computeIfAbsent(k, f);
        }

        @Override
        public DataLayer computeIfPresent(long k, BiFunction<? super Long, ? super DataLayer, ? extends DataLayer> f) {
            return flat().computeIfPresent(k, f);
        }

        @Override
        public DataLayer compute(long k, BiFunction<? super Long, ? super DataLayer, ? extends DataLayer> f) {
            return flat().compute(k, f);
        }

        @Override
        public DataLayer merge(long k, DataLayer v, BiFunction<? super DataLayer, ? super DataLayer, ? extends DataLayer> f) {
            return flat().merge(k, v, f);
        }

        @Override
        public void putAll(Map<? extends Long, ? extends DataLayer> m) {
            flat().putAll(m);
        }

        @Override
        public void clear() {
            flat().clear();
        }

        @Override
        public void ensureCapacity(int capacity) {
            flat().ensureCapacity(capacity);
        }

        @Override
        public boolean trim() {
            return flat().trim();
        }

        @Override
        public boolean trim(int n) {
            return flat().trim(n);
        }

        @Override
        public void defaultReturnValue(DataLayer rv) {
            flat().defaultReturnValue(rv);
        }

        @Override
        public DataLayer defaultReturnValue() {
            Long2ObjectOpenHashMap<DataLayer> f = this.flat;
            return f == null ? null : f.defaultReturnValue();
        }

        @Override
        public Long2ObjectOpenHashMap<DataLayer> clone() {
            return flat().clone();
        }

        @Override
        public int hashCode() {
            return flat().hashCode();
        }

        @Override
        public boolean equals(Object o) {
            return o == this || flat().equals(o);
        }

        @Override
        public String toString() {
            return flat().toString();
        }
    }
}
