package ee.vance.antimatter.batch;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmptyBatchTest {
    @Test
    void minecraftFlushesTheSharedBatchThenUsesTheOneArgumentOverload() throws Exception {
        String name = "net/minecraft/client/renderer/MultiBufferSource$BufferSource";
        String one = "(Lnet/minecraft/client/renderer/RenderType;)V";
        ClassNode source = new ClassNode();
        try (var stream = getClass().getResourceAsStream("/" + name + ".class")) {
            assertNotNull(stream);
            new ClassReader(stream).accept(source, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        List<String> calls = new ArrayList<>();
        List<String> single = new ArrayList<>();
        for (var method : source.methods) {
            if (!method.name.equals("endBatch")) continue;
            for (var instruction : method.instructions) {
                if (!(instruction instanceof MethodInsnNode call)) continue;
                if (method.desc.equals("()V") && call.owner.equals(name)) calls.add(call.name + call.desc);
                if (method.desc.equals(one)) single.add(call.owner + "." + call.name);
            }
        }
        assertEquals(List.of("endLastBatch()V", "endBatch" + one), calls);
        assertEquals(List.of("java/util/Map.remove", name + ".endBatch"), single);
        Class<?> key = Class.forName("net.minecraft.client.renderer.RenderType$CompositeRenderType", false,
                getClass().getClassLoader());
        assertEquals(Object.class, key.getMethod("hashCode").getDeclaringClass());
    }

    private static class Key {
    }

    private static final class CustomKey extends Key {
    }

    @Test
    void onlyPlainKeysAndEmptyPlainMapsQualify() {
        Key key = new Key();
        Map<Key, Object> map = new HashMap<>();
        assertTrue(EmptyBatch.empty(map, key, Key.class));
        assertFalse(EmptyBatch.empty(map, null, Key.class));
        assertFalse(EmptyBatch.empty(map, key, null));
        assertFalse(EmptyBatch.empty(map, new CustomKey(), Key.class));
        assertFalse(EmptyBatch.empty(new HashMap<>() {
            @Override
            public boolean isEmpty() {
                throw new AssertionError("the shortcut must not query a custom map");
            }
        }, key, Key.class));
        map.put(new Key(), new Object());
        assertFalse(EmptyBatch.empty(map, key, Key.class));
    }

    @Test
    void aSharedFlushCanLeaveEveryFixedTypeIdle() {
        Map<Key, Integer> map = new HashMap<>();
        Key shared = new Key();
        map.put(shared, 42);
        map.remove(shared);
        for (int i = 0; i < 256; i++) {
            assertTrue(EmptyBatch.empty(map, new Key(), Key.class));
        }
    }

    @Test
    void drawsAndCustomCallbacksCanReopenTheSourceMidFlush() {
        Key[] fixed = {new Key(), new Key(), new Key(), new Key(), new CustomKey(),
                new Key(), new Key(), new Key(), new Key(), new Key()};
        for (int mask = 0; mask < (1 << fixed.length); mask++) {
            assertEquals(flush(fixed, mask, false), flush(fixed, mask, true), "open mask " + mask);
        }
    }

    private record Result(List<Integer> calls, Map<Key, Integer> remaining) {}

    private static Result flush(Key[] fixed, int mask, boolean shortcut) {
        Map<Key, Integer> map = new HashMap<>();
        for (int i = 0; i < fixed.length; i++) {
            if ((mask & (1 << i)) != 0) map.put(fixed[i], i);
        }
        List<Integer> calls = new ArrayList<>();
        for (Key key : fixed) {
            if (shortcut && EmptyBatch.empty(map, key, Key.class)) continue;
            if (key instanceof CustomKey) {
                calls.add(-1);
                map.put(fixed[6], 16);
            }
            Integer builder = map.remove(key);
            if (builder != null) {
                calls.add(builder);
                if (builder == 0) map.put(fixed[1], 11);
                if (builder == 8) map.put(fixed[0], 10);
            }
        }
        return new Result(calls, map);
    }
}
