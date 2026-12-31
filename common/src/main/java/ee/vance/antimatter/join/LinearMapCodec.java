package ee.vance.antimatter.join;

import com.google.common.collect.ImmutableMap;
import com.mojang.datafixers.util.Pair;
import com.mojang.datafixers.util.Unit;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.Lifecycle;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.codecs.UnboundedMapCodec;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;

import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * DataFixerUpper's map codec in linear time. DFU 8.0.16 collects decoded entries in an {@code Object2ObjectArrayMap}
 * (a linear search per insertion), so a map with n entries costs n²/2 key comparisons. A player's advancement file
 * on a 7,000-advancement pack is one such map: 25 million comparisons on the server thread, between the end of the
 * configuration phase and the player entering the world (2.1 s of the server thread's time with a pack of 174 mods).
 *
 * <p>This is the same algorithm with an insertion-ordered hash map: the same entries in the same order, the first of
 * two equal keys kept, the same error texts and partial results, the same lifecycle; encoding is vanilla's. Any
 * failure inside falls back to the vanilla codec. Proven equal by {@code LinearMapCodecTest}.
 */
public final class LinearMapCodec<K, V> implements Codec<Map<K, V>> {
    private final UnboundedMapCodec<K, V> vanilla;
    private final Feature feature;

    public LinearMapCodec(UnboundedMapCodec<K, V> vanilla, Feature feature) {
        this.vanilla = vanilla;
        this.feature = feature;
    }

    @Override
    public <T> DataResult<Pair<Map<K, V>, T>> decode(DynamicOps<T> ops, T input) {
        if (feature != null && !feature.on()) {
            return vanilla.decode(ops, input);
        }
        try {
            return ops.getMap(input).setLifecycle(Lifecycle.stable()).flatMap(map -> decodeMap(ops, map)).map(r -> Pair.of(r, input));
        } catch (Throwable t) {
            // First the vanilla codec: when it throws as well, the file (or an entry's codec) is at fault, not this one.
            DataResult<Pair<Map<K, V>, T>> r = vanilla.decode(ops, input);
            if (feature != null) {
                Guard.fail(feature, t);
            }
            return r;
        }
    }

    @Override
    public <T> DataResult<T> encode(Map<K, V> input, DynamicOps<T> ops, T prefix) {
        return vanilla.encode(input, ops, prefix);
    }

    private <T> DataResult<Map<K, V>> decodeMap(DynamicOps<T> ops, MapLike<T> input) {
        Object2ObjectLinkedOpenHashMap<K, V> read = new Object2ObjectLinkedOpenHashMap<>();
        Stream.Builder<Pair<T, T>> failed = Stream.builder();
        DataResult<Unit> result = input.entries().reduce(DataResult.success(Unit.INSTANCE, Lifecycle.stable()), (r, pair) -> {
            DataResult<K> k = vanilla.keyCodec().parse(ops, pair.getFirst());
            DataResult<V> v = vanilla.elementCodec().parse(ops, pair.getSecond());
            DataResult<Pair<K, V>> entryResult = k.apply2stable(Pair::of, v);
            Optional<Pair<K, V>> entry = entryResult.resultOrPartial();
            if (entry.isPresent()) {
                V existing = read.putIfAbsent(entry.get().getFirst(), entry.get().getSecond());
                if (existing != null) {
                    failed.add(pair);
                    return r.apply2stable((u, p) -> u, DataResult.error(() -> "Duplicate entry for key: '" + entry.get().getFirst() + "'"));
                }
            }
            if (entryResult.isError()) {
                failed.add(pair);
            }
            return r.apply2stable((u, p) -> u, entryResult);
        }, (r1, r2) -> r1.apply2stable((u1, u2) -> u1, r2));
        Map<K, V> elements = ImmutableMap.copyOf(read);
        T errors = ops.createMap(failed.build());
        return result.map(unit -> elements).setPartial(elements).mapError(e -> e + " missed input: " + errors);
    }

    @Override
    public String toString() {
        return vanilla.toString();
    }
}
