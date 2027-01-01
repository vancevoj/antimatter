package ee.vance.antimatter.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;

/** The original graphics switch also controls shadows. Clouds have only on and off. */
final class Quality {
    private Quality() { }
    static final int MAX_DISTANCE = 16;
    static int clouds(GameSettings o) { return o.clouds ? 2 : 1; }
    static boolean shadows(GameSettings o) { return o.fancyGraphics; }
    static boolean inWorld(Minecraft mc) { return mc.renderViewEntity != null; }
    static void apply(GameSettings o, int clouds, boolean shadows) { o.clouds = clouds == 2; }
}
