package rip.antimatter.terrain;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraftforge.client.ForgeHooksClient;

/** A block handler or RenderWorldEvent listener can draw directly into the display list.
 * Keep Forge's original lists if another mod may use them. */
public final class SectionHooks {
    private SectionHooks() { }
    static boolean supported() {
        for (ModContainer m : Loader.instance().getActiveModList()) {
            String id = m.getModId();
            if (id.equals("antimatter_shaders") && rip.antimatter.shading.Shaders.installed()) continue;
            if (!id.equals("minecraft") && !id.equals("mcp") && !id.equals("FML") && !id.equals("Forge")
                    && !id.equals("Minecraft") && !id.equals("antimatter")) return false;
        }
        return true;
    }
    public static void before(WorldRenderer w, int pass) { ForgeHooksClient.onPreRenderWorld(w, pass); }
    public static void after(WorldRenderer w, int pass) { ForgeHooksClient.onPostRenderWorld(w, pass); }
}
