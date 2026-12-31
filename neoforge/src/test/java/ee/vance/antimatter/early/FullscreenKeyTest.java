package ee.vance.antimatter.early;

import com.mojang.blaze3d.platform.InputConstants;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The early window has to hear the same key as the game, whatever stands in options.txt. */
class FullscreenKeyTest {
    /** Minecraft 26.x counts keys as SDL does, 1.21.1 as GLFW. */
    private static final boolean SDL = InputConstants.getKey("key.keyboard.f11").getValue() == 68;

    private static FullscreenKey of(String saved) {
        return FullscreenKey.of(saved, SDL);
    }

    /** Every key the game has a name for: this one, and no other. */
    @Test
    void theGamesOwnTable() throws ReflectiveOperationException {
        Field f = InputConstants.Key.class.getDeclaredField("NAME_MAP");
        f.setAccessible(true);
        Map<?, ?> all = (Map<?, ?>) f.get(null);
        List<InputConstants.Key> keys = new ArrayList<>();
        for (Object k : all.values()) {
            keys.add((InputConstants.Key) k);
        }
        assertTrue(keys.size() > 100);
        for (InputConstants.Key k : keys) {
            FullscreenKey mine = of(k.getName());
            boolean mouse = k.getType() == InputConstants.Type.MOUSE, none = k.equals(InputConstants.UNKNOWN);
            for (int code = -1; code < 400; code++) {
                assertEquals(!mouse && !none && code == k.getValue(), mine.key(code, 7), k.getName() + " and key " + code);
                assertEquals(mouse && code == k.getValue(), mine.mouse(code), k.getName() + " and button " + code);
            }
        }
    }

    @Test
    void f11WhenNothingIsSaved() {
        int f11 = InputConstants.getKey("key.keyboard.f11").getValue(), f10 = InputConstants.getKey("key.keyboard.f10").getValue();
        assertTrue(of(null).key(f11, 0));
        assertFalse(of(null).key(f10, 0));
    }

    /** NeoForge writes a modifier behind the name and does not ask for it with this key. */
    @Test
    void aModifierIsNotPartOfTheName() {
        int g = InputConstants.getKey("key.keyboard.g").getValue();
        assertTrue(of("key.keyboard.g:CONTROL").key(g, 0));
        assertTrue(of("key.keyboard.g:NONE").key(g, 0));
    }

    @Test
    void numbersInsteadOfNames() {
        assertTrue(of("key.keyboard.200").key(200, 0));
        assertTrue(of("key.mouse.12").mouse(InputConstants.getKey("key.mouse.12").getValue()));
        if (!SDL) {
            assertTrue(of("scancode.95").key(-1, 95), "a key GLFW has no name for");
            assertFalse(of("scancode.95").key(95, 95), "one it has a name for");
        }
    }

    @Test
    void nothingInstead() {
        for (String s : new String[]{"key.keyboard.unknown", "key.keyboard.", "key.keyboard.nonsense", "", "key.mouse.x", "joystick.3"}) {
            FullscreenKey none = of(s);
            for (int i = -1; i < 400; i++) {
                assertFalse(none.key(i, i), s);
                assertFalse(none.mouse(i), s);
            }
        }
    }
}
