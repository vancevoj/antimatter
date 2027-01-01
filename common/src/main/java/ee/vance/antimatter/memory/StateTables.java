package ee.vance.antimatter.memory;

import com.google.common.collect.ArrayTable;
import com.google.common.collect.HashBasedTable;
import com.google.common.collect.Table;
import net.minecraft.world.level.block.state.StateHolder;
import net.minecraft.world.level.block.state.properties.Property;

import java.lang.ref.WeakReference;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Block and fluid state neighbour tables without the tables.
 *
 * <p>Vanilla gives every state its own Guava ArrayTable (property x value to the neighbouring state) so that
 * {@code setValue} can find the state with one property changed: on a big pack 400 k tables, several hundred bytes
 * each, every one of them derivable from the definition. A definition's states are the cartesian product of its
 * properties' values, enumerated with the last property changing fastest; so the neighbour of state {@code i} with
 * property {@code r} moved from value index {@code c} to {@code v} is state {@code i + (v - c) * stride[r]}.
 *
 * <p>The order is not assumed: every definition is checked state by state (each state's values must sit at its
 * index's digits, values unique per property) before it gets the light table; one that fails keeps vanilla's.
 * The light table answers {@code get} by that arithmetic; any other call (mods reading the table some other way, or
 * writing to it) first builds vanilla's exact table for that state, the same way vanilla does, and from then on
 * that state's table is the vanilla one.
 */
public final class StateTables {
    private static final ThreadLocal<Object[]> BUILDING = new ThreadLocal<>();
    private static final Object FAIL = new Object();
    private static final AtomicLong LIGHT = new AtomicLong(), DEFINITIONS = new AtomicLong(), REFUSED = new AtomicLong(), BUILT = new AtomicLong();

    private StateTables() {
    }

    /** The light table for {@code self}, or null when its definition does not prove the layout (vanilla builds its own). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    /** FerriteCore replaces the same tables with its own: one of the two is enough. */
    public static final boolean OTHERS = ferriteCore();

    private static boolean ferriteCore() {
        var ids = ee.vance.antimatter.platform.Mods.ids();
        return ids != null && ids.contains("ferritecore");
    }

    public static <S> Table<Property<?>, Comparable<?>, S> neighbours(StateHolder<?, S> self, Map<Map<Property<?>, Comparable<?>>, S> possible) {
        Object[] b = BUILDING.get();
        Index idx;
        if (b != null && ((WeakReference<?>) b[0]).get() == possible) {
            idx = b[1] == FAIL ? null : (Index) b[1];
        } else {
            idx = Index.build((Map) possible);
            BUILDING.set(new Object[]{new WeakReference<>(possible), idx == null ? FAIL : idx});
            if (idx == null) {
                REFUSED.incrementAndGet();
            } else {
                DEFINITIONS.incrementAndGet();
            }
        }
        if (idx == null) {
            return null;
        }
        int i = idx.indexOf(self.getValues());
        if (i < 0 || idx.states[i] != self) {
            return null;
        }
        LIGHT.incrementAndGet();
        return new Light<>(idx, i);
    }

    /** One definition: its properties, their values in enumeration order, strides, states in order. */
    static final class Index {
        final Property<?>[] props;
        final Object[][] vals;
        final int[] stride;
        final Object[] states;

        private Index(Property<?>[] props, Object[][] vals, int[] stride, Object[] states) {
            this.props = props;
            this.vals = vals;
            this.stride = stride;
            this.states = states;
        }

        static Index build(Map<Map<Property<?>, Comparable<?>>, Object> possible) {
            if (possible.isEmpty()) {
                return null;
            }
            Object[] states = possible.values().toArray();
            Map<Property<?>, Comparable<?>> first = ((StateHolder<?, ?>) states[0]).getValues();
            Property<?>[] props = first.keySet().toArray(new Property<?>[0]);
            int n = props.length;
            Object[][] vals = new Object[n][];
            int[] stride = new int[n];
            long total = 1;
            for (int r = n - 1; r >= 0; r--) {
                Collection<?> pv = props[r].getPossibleValues();
                vals[r] = pv.toArray();
                for (int a = 0; a < vals[r].length; a++) {
                    for (int c = a + 1; c < vals[r].length; c++) {
                        if (vals[r][a].equals(vals[r][c])) {
                            return null;
                        }
                    }
                }
                stride[r] = (int) total;
                total *= vals[r].length;
                if (total > Integer.MAX_VALUE) {
                    return null;
                }
            }
            if (total != states.length) {
                return null;
            }
            for (int k = 0; k < states.length; k++) {
                Map<Property<?>, Comparable<?>> v = ((StateHolder<?, ?>) states[k]).getValues();
                if (v.size() != n) {
                    return null;
                }
                for (int r = 0; r < n; r++) {
                    if (v.get(props[r]) != vals[r][(k / stride[r]) % vals[r].length]) {
                        return null;
                    }
                }
            }
            return new Index(props, vals, stride, states);
        }

        int row(Object property) {
            for (int r = 0; r < props.length; r++) {
                if (props[r] == property) {
                    return r;
                }
            }
            for (int r = 0; r < props.length; r++) {
                if (props[r].equals(property)) {
                    return r;
                }
            }
            return -1;
        }

        int col(int r, Object value) {
            Object[] v = vals[r];
            for (int c = 0; c < v.length; c++) {
                if (v[c] == value) {
                    return c;
                }
            }
            if (value == null) {
                return -1;
            }
            for (int c = 0; c < v.length; c++) {
                if (v[c].equals(value)) {
                    return c;
                }
            }
            return -1;
        }

        int indexOf(Map<Property<?>, Comparable<?>> values) {
            int i = 0;
            for (int r = 0; r < props.length; r++) {
                int c = col(r, values.get(props[r]));
                if (c < 0) {
                    return -1;
                }
                i += c * stride[r];
            }
            return i;
        }

        int digit(int i, int r) {
            return (i / stride[r]) % vals[r].length;
        }
    }

    /**
     * A state's neighbour table: get by arithmetic, everything else on vanilla's own table built on first use.
     * Equal to vanilla's for every call (same answers, same exceptions, same iteration order).
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static final class Light<S> implements Table<Property<?>, Comparable<?>, S> {
        private final Index idx;
        private final int i;
        private volatile Table<Property<?>, Comparable<?>, S> full;

        Light(Index idx, int i) {
            this.idx = idx;
            this.i = i;
        }

        @Override
        public S get(Object rowKey, Object columnKey) {
            Table<Property<?>, Comparable<?>, S> f = full;
            if (f != null) {
                return f.get(rowKey, columnKey);
            }
            int r = idx.row(rowKey);
            if (r < 0) {
                return null;
            }
            int v = idx.col(r, columnKey);
            int c = idx.digit(i, r);
            if (v < 0 || v == c) {
                return null;
            }
            return (S) idx.states[i + (v - c) * idx.stride[r]];
        }

        /** Vanilla's table for this state, built exactly as StateHolder.populateNeighbours builds it. */
        Table<Property<?>, Comparable<?>, S> full() {
            Table<Property<?>, Comparable<?>, S> f = full;
            if (f != null) {
                return f;
            }
            synchronized (this) {
                if (full == null) {
                    Table<Property<?>, Comparable<?>, S> table = HashBasedTable.create();
                    Map<Property<?>, Comparable<?>> values = ((StateHolder<?, ?>) idx.states[i]).getValues();
                    for (Map.Entry<Property<?>, Comparable<?>> e : values.entrySet()) {
                        Property<?> property = e.getKey();
                        int r = idx.row(property);
                        for (Comparable<?> comparable : property.getPossibleValues()) {
                            if (!comparable.equals(e.getValue())) {
                                int v = idx.col(r, comparable);
                                table.put(property, comparable, (S) idx.states[i + (v - idx.digit(i, r)) * idx.stride[r]]);
                            }
                        }
                    }
                    full = table.isEmpty() ? table : ArrayTable.create(table);
                    BUILT.incrementAndGet();
                }
                return full;
            }
        }

        @Override
        public boolean contains(Object rowKey, Object columnKey) {
            return full().contains(rowKey, columnKey);
        }

        @Override
        public boolean containsRow(Object rowKey) {
            return full().containsRow(rowKey);
        }

        @Override
        public boolean containsColumn(Object columnKey) {
            return full().containsColumn(columnKey);
        }

        @Override
        public boolean containsValue(Object value) {
            return full().containsValue(value);
        }

        @Override
        public boolean isEmpty() {
            return full().isEmpty();
        }

        @Override
        public int size() {
            return full().size();
        }

        @Override
        public void clear() {
            full().clear();
        }

        @Override
        public S put(Property<?> rowKey, Comparable<?> columnKey, S value) {
            return full().put(rowKey, columnKey, value);
        }

        @Override
        public void putAll(Table<? extends Property<?>, ? extends Comparable<?>, ? extends S> table) {
            full().putAll(table);
        }

        @Override
        public S remove(Object rowKey, Object columnKey) {
            return full().remove(rowKey, columnKey);
        }

        @Override
        public Map<Comparable<?>, S> row(Property<?> rowKey) {
            return full().row(rowKey);
        }

        @Override
        public Map<Property<?>, S> column(Comparable<?> columnKey) {
            return full().column(columnKey);
        }

        @Override
        public Set<Cell<Property<?>, Comparable<?>, S>> cellSet() {
            return full().cellSet();
        }

        @Override
        public Set<Property<?>> rowKeySet() {
            return full().rowKeySet();
        }

        @Override
        public Set<Comparable<?>> columnKeySet() {
            return full().columnKeySet();
        }

        @Override
        public Collection<S> values() {
            return full().values();
        }

        @Override
        public Map<Property<?>, Map<Comparable<?>, S>> rowMap() {
            return full().rowMap();
        }

        @Override
        public Map<Comparable<?>, Map<Property<?>, S>> columnMap() {
            return full().columnMap();
        }

        @Override
        public boolean equals(Object o) {
            return o == this || full().equals(o instanceof Light<?> l ? l.full() : o);
        }

        @Override
        public int hashCode() {
            return full().hashCode();
        }

        @Override
        public String toString() {
            return full().toString();
        }
    }

    public static String line() {
        return String.format(Locale.ROOT, "State neighbour tables: %d states answered by arithmetic over %d definitions (%d definitions kept vanilla's), %d full tables built on demand",
                LIGHT.get(), DEFINITIONS.get(), REFUSED.get(), BUILT.get());
    }
}
