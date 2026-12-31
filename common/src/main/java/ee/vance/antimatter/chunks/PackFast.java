package ee.vance.antimatter.chunks;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.sim.ForeignMixins;
import net.minecraft.core.IdMap;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.LongStream;

/**
 * chunks.packFast: a section's palette compacted for saving without the per section scratch.
 *
 * <p>Vanilla's {@code PalettedContainer.pack} (every section of every chunk saved: unloads behind a moving player,
 * proto chunks at the edge of generation, autosaves) allocates a 4096 entry int array and a fresh hash palette per
 * section, and asks that hash palette for every run of equal entries (on a 4 thread computer flying into new terrain:
 * 14 MB/s of the server thread's garbage and about 12% of its time). Here the entries are unpacked into a per thread
 * scratch array and renumbered through a small table indexed by the old palette id, values compared by identity as
 * the hash palette does, ids given in first occurrence order. Same palette list, same packed longs, same exceptions
 * (an unknown id throws from the same {@code valueFor}).
 *
 * <p>Only palettes of up to 8 bits (linear and hash palettes; the global palette of rare mixed sections keeps
 * vanilla's path). Every 256th pack is also run through vanilla's and compared; any difference turns it off. Steps
 * aside when another mod's mixin touches pack.
 */
public final class PackFast {
    private static final int CHECK_EVERY = 256;
    private static final VarHandle DATA;
    private static final MethodHandle STORAGE;
    private static final MethodHandle PALETTE;
    private static final MethodHandle BITS_FOR_SERIALIZATION;
    private static final String INIT_ERROR;

    static {
        VarHandle data = null;
        MethodHandle storage = null;
        MethodHandle palette = null;
        MethodHandle bits = null;
        String err = null;
        try {
            MethodHandles.Lookup l = MethodHandles.privateLookupIn(PalettedContainer.class, MethodHandles.lookup());
            Class<?> dataClass = Class.forName("net.minecraft.world.level.chunk.PalettedContainer$Data", false, PalettedContainer.class.getClassLoader());
            data = l.findVarHandle(PalettedContainer.class, "data", dataClass);
            storage = l.findVirtual(dataClass, "storage", MethodType.methodType(BitStorage.class)).asType(MethodType.methodType(BitStorage.class, Object.class));
            palette = l.findVirtual(dataClass, "palette", MethodType.methodType(Palette.class)).asType(MethodType.methodType(Palette.class, Object.class));
            MethodHandles.Lookup ls = MethodHandles.privateLookupIn(PalettedContainer.Strategy.class, MethodHandles.lookup());
            bits = ls.findVirtual(PalettedContainer.Strategy.class, "calculateBitsForSerialization", MethodType.methodType(int.class, IdMap.class, int.class));
        } catch (Throwable t) {
            err = t.toString();
        }
        DATA = data;
        STORAGE = storage;
        PALETTE = palette;
        BITS_FOR_SERIALIZATION = bits;
        INIT_ERROR = err;
    }

    /** Per thread: the unpacked entries, the old id to new id table, the values given new ids. */
    private static final class Scratch {
        final int[] entries = new int[4096];
        final int[] map = new int[256];
        final Object[] values = new Object[256];
    }

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    public static long fast;
    public static long verified;
    public static long mismatches;
    private static volatile int state;
    private static int calls;

    private PackFast() {
    }

    static boolean ready() {
        int s = state;
        if (s == 0) {
            s = check();
        }
        return s > 0 && Feature.CHUNK_PACK.on();
    }

    private static synchronized int check() {
        if (state != 0) {
            return state;
        }
        int s = 1;
        if (INIT_ERROR != null) {
            Guard.disable(Feature.CHUNK_PACK, "palette internals not found: " + INIT_ERROR);
            s = -1;
        } else {
            try {
                String who = ForeignMixins.touching("net.minecraft.world.level.chunk.PalettedContainer", Set.of("pack", "swapPalette"));
                if (who != null) {
                    Guard.disable(Feature.CHUNK_PACK, "another mod changes palette packing (" + who + ")");
                    s = -1;
                } else {
                    Log.info("chunks.packFast: section palettes compacted for saving through a per thread table");
                }
            } catch (Throwable t) {
                Guard.fail(Feature.CHUNK_PACK, t);
                s = -1;
            }
        }
        state = s;
        return s;
    }

    /** Vanilla's pack, as an operation the caller provides (the wrapped original). */
    public interface Vanilla<T> {
        PalettedContainerRO.PackedData<T> pack(IdMap<T> registry, PalettedContainer.Strategy strategy);
    }

    /** {@code PalettedContainer.pack}: the fast path where it applies, else vanilla's. Never changes the result. */
    public static <T> PalettedContainerRO.PackedData<T> pack(PalettedContainer<T> self, IdMap<T> registry, PalettedContainer.Strategy strategy,
                                                             Vanilla<T> vanilla) {
        if (!ready()) {
            return vanilla.pack(registry, strategy);
        }
        PalettedContainerRO.PackedData<T> mine;
        try {
            mine = fastPack(self, registry, strategy);
        } catch (Throwable t) {
            if (!(t instanceof net.minecraft.world.level.chunk.MissingPaletteEntryException)) { // a damaged section: the game says so itself, the feature stays on
                Guard.fail(Feature.CHUNK_PACK, t);
            }
            return vanilla.pack(registry, strategy);
        }
        if (mine == null) {
            return vanilla.pack(registry, strategy);
        }
        fast++;
        if (++calls >= CHECK_EVERY) {
            calls = 0;
            mine = verify(mine, vanilla.pack(registry, strategy));
        }
        return mine;
    }

    /** The fast pack, or null where vanilla's path applies (wide palette, a value the palette does not hold). */
    @SuppressWarnings("unchecked")
    static <T> PalettedContainerRO.PackedData<T> fastPack(PalettedContainer<T> self, IdMap<T> registry, PalettedContainer.Strategy strategy) throws Throwable {
        int size = strategy.size();
        Scratch sc = SCRATCH.get();
        if (size > sc.entries.length) {
            return null;
        }
        self.acquire();
        try {
            Object data = DATA.getVolatile(self);
            BitStorage storage = (BitStorage) STORAGE.invokeExact(data);
            Palette<T> palette = (Palette<T>) PALETTE.invokeExact(data);
            int bits = storage.getBits();
            if (bits > 8 || storage.getSize() != size) {
                return null;
            }
            int[] a = sc.entries;
            int[] map = sc.map;
            Object[] values = sc.values;
            Arrays.fill(map, 0, 1 << bits, -1);
            storage.unpack(a);
            int n = 0;
            int prevIn = -1;
            int prevOut = -1;
            try {
                for (int k = 0; k < size; k++) {
                    int l = a[k];
                    if (l != prevIn) {
                        prevIn = l;
                        int m = l >= 0 && l < 256 ? map[l] : -2;
                        if (m < 0) {
                            if (m == -2) {
                                return null; // an id the table cannot hold: vanilla's path
                            }
                            T v = palette.valueFor(l);
                            if (v == null) {
                                return null; // vanilla's hash palette would hold a null it never lists
                            }
                            m = -1;
                            for (int i = 0; i < n; i++) {
                                if (values[i] == v) {
                                    m = i;
                                    break;
                                }
                            }
                            if (m < 0) {
                                m = n;
                                values[n++] = v;
                            }
                            map[l] = m;
                        }
                        prevOut = m;
                    }
                    a[k] = prevOut;
                }
                List<T> entries = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    entries.add((T) values[i]);
                }
                int j = (int) BITS_FOR_SERIALIZATION.invokeExact(strategy, (IdMap<?>) registry, n);
                Optional<LongStream> stored;
                if (j != 0) {
                    SimpleBitStorage packed = new SimpleBitStorage(j, size, a);
                    stored = Optional.of(Arrays.stream(packed.getRaw()));
                } else {
                    stored = Optional.empty();
                }
                return new PalettedContainerRO.PackedData<>(entries, stored);
            } finally {
                Arrays.fill(values, 0, n, null);
            }
        } finally {
            self.release();
        }
    }

    /** Compares the fast result with vanilla's; returns a fresh copy of the one to use (the streams are consumed). */
    private static <T> PalettedContainerRO.PackedData<T> verify(PalettedContainerRO.PackedData<T> mine, PalettedContainerRO.PackedData<T> theirs) {
        long[] a = mine.storage().map(LongStream::toArray).orElse(null);
        long[] b = theirs.storage().map(LongStream::toArray).orElse(null);
        boolean same = Arrays.equals(a, b) && mine.paletteEntries().size() == theirs.paletteEntries().size();
        for (int i = 0; same && i < mine.paletteEntries().size(); i++) {
            same = mine.paletteEntries().get(i) == theirs.paletteEntries().get(i);
        }
        verified++;
        if (!same) {
            mismatches++;
            Guard.disable(Feature.CHUNK_PACK, "a packed section differed from vanilla's (" + mine.paletteEntries().size() + " against "
                    + theirs.paletteEntries().size() + " palette entries)");
        }
        return new PalettedContainerRO.PackedData<>(theirs.paletteEntries(), b == null ? Optional.empty() : Optional.of(Arrays.stream(b)));
    }

    public static String line() {
        String st = Feature.CHUNK_PACK.on() ? (state < 0 ? "stepped aside" : "on") : (Guard.blocked(Feature.CHUNK_PACK) ? "stepped aside" : "off");
        return String.format(java.util.Locale.ROOT, "section packing for saves %s: %d fast; %d checked against vanilla, %d differed", st, fast, verified, mismatches);
    }
}
