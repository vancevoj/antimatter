package ee.vance.antimatter.join;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.UnboundedMapCodec;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The linear map codec gives exactly vanilla DFU's results: entries, order, errors, partial results, lifecycle. */
class LinearMapCodecTest {
    // Lower-cased keys make "Key" and "key" one key: the duplicate path.
    private static final Codec<String> KEY = Codec.STRING.xmap(s -> s.toLowerCase(java.util.Locale.ROOT), s -> s);
    private static final Codec<List<Integer>> VALUE = Codec.INT.listOf();

    private static void same(JsonElement in) {
        UnboundedMapCodec<String, List<Integer>> vanilla = Codec.unboundedMap(KEY, VALUE);
        LinearMapCodec<String, List<Integer>> linear = new LinearMapCodec<>(vanilla, null);
        DataResult<Pair<Map<String, List<Integer>>, JsonElement>> a = vanilla.decode(JsonOps.INSTANCE, in);
        DataResult<Pair<Map<String, List<Integer>>, JsonElement>> b = linear.decode(JsonOps.INSTANCE, in);
        assertEquals(a.isError(), b.isError());
        assertEquals(a.lifecycle(), b.lifecycle());
        assertEquals(a.error().map(e -> e.message()), b.error().map(e -> e.message()));
        var pa = a.resultOrPartial().map(Pair::getFirst).orElse(null);
        var pb = b.resultOrPartial().map(Pair::getFirst).orElse(null);
        assertEquals(pa, pb);
        if (pa != null) {
            assertEquals(new ArrayList<>(pa.keySet()), new ArrayList<>(pb.keySet()), "same order");
            assertEquals(vanilla.encodeStart(JsonOps.INSTANCE, pa), linear.encodeStart(JsonOps.INSTANCE, pb));
        }
    }

    private static JsonArray ints(int... v) {
        JsonArray a = new JsonArray();
        for (int i : v) {
            a.add(i);
        }
        return a;
    }

    @Test
    void validMapsMatch() {
        JsonObject o = new JsonObject();
        for (int i = 0; i < 3000; i++) {
            o.add("namespace:path/" + Integer.toString(i * 7919 % 3000, 36), ints(i, i + 1));
        }
        same(o);
        same(new JsonObject());
    }

    @Test
    void errorsAndDuplicatesMatch() {
        JsonObject o = new JsonObject();
        o.add("a", ints(1));
        o.add("A", ints(2));
        o.addProperty("b", "not a list");
        o.add("c", ints(3));
        o.add("C", ints(4));
        same(o);
        same(ints(1, 2));
    }

    @Test
    void linearIsFasterOnLargeMaps() {
        JsonObject o = new JsonObject();
        for (int i = 0; i < 8000; i++) {
            o.add("modid:advancements/some_long_path_" + i, ints(i));
        }
        UnboundedMapCodec<String, List<Integer>> vanilla = Codec.unboundedMap(KEY, VALUE);
        LinearMapCodec<String, List<Integer>> linear = new LinearMapCodec<>(vanilla, null);
        for (int w = 0; w < 2; w++) {
            vanilla.decode(JsonOps.INSTANCE, o);
            linear.decode(JsonOps.INSTANCE, o);
        }
        long t0 = System.nanoTime();
        vanilla.decode(JsonOps.INSTANCE, o);
        long t1 = System.nanoTime();
        linear.decode(JsonOps.INSTANCE, o);
        long t2 = System.nanoTime();
        System.out.printf("8000 entries: vanilla %.1f ms, linear %.1f ms%n", (t1 - t0) / 1e6, (t2 - t1) / 1e6);
        assertTrue(t2 - t1 < t1 - t0, "linear decode should beat the quadratic one on 8000 entries");
    }
}
