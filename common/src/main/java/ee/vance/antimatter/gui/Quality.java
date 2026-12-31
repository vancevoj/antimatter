package ee.vance.antimatter.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;

final class Quality {
    private Quality() { }
    static final int MAX_DISTANCE = 32;
    static int clouds(GameSettings o) { return o.clouds; }
    static boolean shadows(GameSettings o) { return o.entityShadows; }
    static boolean inWorld(Minecraft mc) { return mc.getRenderViewEntity() != null; }
    static void apply(GameSettings o, int clouds, boolean shadows) {
        o.clouds = clouds;
        o.entityShadows = shadows;
    }
}
