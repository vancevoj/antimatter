package ee.vance.antimatter.replay;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Map;

/** Per block entity type record: what the ledger learned this session. */
final class TypeProfile {
    private static final Map<BlockEntityType<?>, TypeProfile> ALL = new IdentityHashMap<>();

    final String name;
    long captures;
    long tainted;
    long strikes;
    long cachedEver;
    long verifyFails;
    int taintBits;
    int cachedNow;
    boolean dynamic;
    int impureRenders;
    /** Per field of {@link #fpClass}: changes without and with a visible effect; masked after 64 harmless changes. */
    Class<?> fpClass;
    long[] fpNoise;
    long[] fpSignal;
    boolean[] fpMasked;
    int fpMaskedCount;
    String reason = "";
    /** Average cost of one capture render in ns (the renderer's own work plus recording). */
    double berNs;

    private TypeProfile(String name) {
        this.name = name;
    }

    static TypeProfile of(BlockEntityType<?> type) {
        TypeProfile p = ALL.get(type);
        if (p == null) {
            var key = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type);
            p = new TypeProfile(key == null ? type.toString() : key.toString());
            ALL.put(type, p);
        }
        return p;
    }

    static Collection<TypeProfile> all() {
        return ALL.values();
    }

    static void clear() {
        ALL.clear();
    }

    void sampleCost(long ns) {
        berNs = berNs == 0 ? ns : berNs * 0.95 + ns * 0.05;
    }

    /** Mask only for the class the statistics were collected on; other classes get no mask. */
    boolean[] maskFor(Object be) {
        return be.getClass() == fpClass ? fpMasked : null;
    }

    /** Learn from a fingerprint-triggered re-check: which fields changed, and whether the output changed. */
    String observe(Object be, long[] before, long[] after, boolean sameOutput) {
        if (before == null || after == null || before.length != after.length) {
            return null;
        }
        if (fpClass == null) {
            fpClass = be.getClass();
            fpNoise = new long[after.length];
            fpSignal = new long[after.length];
            fpMasked = new boolean[after.length];
        }
        if (be.getClass() != fpClass) {
            return null;
        }
        String newlyMasked = null;
        for (int i = 0; i < after.length; i++) {
            if (before[i] == after[i]) {
                continue;
            }
            if (sameOutput) {
                if (++fpNoise[i] >= 64 && fpSignal[i] == 0 && !fpMasked[i]) {
                    fpMasked[i] = true;
                    fpMaskedCount++;
                    newlyMasked = String.valueOf(i);
                }
            } else {
                fpSignal[i]++;
            }
        }
        return newlyMasked;
    }

    void markDynamic(String why) {
        if (!dynamic) {
            dynamic = true;
            reason = why;
        }
    }
}
