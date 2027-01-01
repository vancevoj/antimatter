package ee.vance.antimatter.terrain;

import net.minecraft.client.renderer.WorldRenderer;

/** No extra world render passes on a standalone client. */
public final class SectionHooks {
    private SectionHooks() { }
    static boolean supported() { return true; }
    public static void before(WorldRenderer w, int pass) { }
    public static void after(WorldRenderer w, int pass) { }
}
