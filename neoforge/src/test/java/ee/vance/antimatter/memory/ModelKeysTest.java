package ee.vance.antimatter.memory;

import com.mojang.math.Transformation;
import net.minecraft.client.renderer.block.model.Variant;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ModelKeysTest {
    record Key(ResourceLocation id, Transformation rotation, boolean locked) {}

    private static Key key(Variant variant) {
        return new Key(variant.getModelLocation(), variant.getRotation(), variant.isUvLocked());
    }

    @Test
    void repeatedSharedVariantsKeepTheEarliestOwner() throws Exception {
        ResourceLocation id = ResourceLocation.parse("example:test");
        Variant first = new Variant(id, null, false, 1);
        Variant sameKey = new Variant(id, null, false, 3);
        Variant locked = new Variant(id, null, true, 1);
        Variant custom = new Variant(id, null, false, 1) {};
        var order = List.of(first, first, locked, custom, sameKey, first, locked, custom, sameKey);
        var scratch = new IdentityHashMap<Object, Boolean>();
        scratch.put(first, false);
        ModelKeys index = new ModelKeys(scratch, Collections.singletonList(null));
        var constructor = Key.class.getDeclaredConstructor(ResourceLocation.class, Transformation.class, boolean.class);
        Map<Object, Integer> full = new HashMap<>(), reduced = new HashMap<>();
        int builds = 0;
        for (int i = 0; i < order.size(); i++) {
            Variant v = order.get(i);
            full.putIfAbsent(key(v), i);
            if (!index.indexed(v, constructor, reduced)) {
                reduced.putIfAbsent(key(v), i);
                builds++;
            }
            assertEquals(full, reduced);
        }
        assertEquals(5, builds);
        assertEquals(0, reduced.get(key(sameKey)));
        assertEquals(2, reduced.get(key(locked)));
        assertFalse(new ModelKeys(scratch, Collections.singletonList(null)).indexed(first, constructor, new HashMap<>()));
        var unknown = new ModelKeys(scratch, List.of());
        assertFalse(unknown.indexed(first, constructor, reduced));
        assertFalse(unknown.indexed(first, constructor, reduced));
    }
}
