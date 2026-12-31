package ee.vance.antimatter.client;

import net.minecraft.SharedConstants;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A preset that changes Texture Filtering or the mipmaps loaded all resources twice in a row: once for Antimatter and once more
 * for Minecraft's own screen when it closed. Under that screen only Minecraft does it.
 */
class OneReloadTest {
    private static Unsafe unsafe;

    @BeforeAll
    static void game() throws Exception {
        SharedConstants.tryDetectVersion();
        Field f = Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        unsafe = (Unsafe) f.get(null);
    }

    @Test
    void videoSettingsLoadsTheTexturesItself() throws Exception {
        assertTrue(VideoValues.doesItself((VideoSettingsScreen) unsafe.allocateInstance(VideoSettingsScreen.class)));
    }

    @Test
    void everywhereElseAntimatterDoes() throws Exception {
        assertFalse(VideoValues.doesItself(null));
        assertFalse(VideoValues.doesItself((TitleScreen) unsafe.allocateInstance(TitleScreen.class)));
    }
}
