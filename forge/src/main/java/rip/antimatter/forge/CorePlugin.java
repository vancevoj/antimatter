package rip.antimatter.forge;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.ModContainer;
import net.minecraftforge.fml.relauncher.FMLLaunchHandler;
import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;
import net.minecraftforge.fml.relauncher.Side;

import java.io.File;
import java.util.Map;

/** Register only on the client and after Forge has assigned the runtime names. */
@IFMLLoadingPlugin.Name("Antimatter")
@IFMLLoadingPlugin.MCVersion("1.12.2")
@IFMLLoadingPlugin.SortingIndex(1100)
@IFMLLoadingPlugin.TransformerExclusions("rip.antimatter.")
public final class CorePlugin implements IFMLLoadingPlugin {
    @Override public String[] getASMTransformerClass() {
        return FMLLaunchHandler.side() == Side.CLIENT ? new String[]{"rip.antimatter.forge.Transformer"} : new String[0];
    }
    @Override public String getModContainerClass() { return null; }
    @Override public String getSetupClass() { return null; }
    @Override public String getAccessTransformerClass() { return null; }

    /** A mod can sample the game texture in the very first frame. Forge has no list of
     * readers, so keep it current before events start. Only consult loader metadata. */
    static void checkDisplay() {
        if (FMLLaunchHandler.side() != Side.CLIENT || !Feature.DIRECT.on() && !Feature.PRESENT_DIRECT.on()) return;
        for (ModContainer mod : Loader.instance().getModList()) {
            // Our shader client asks Direct for the game framebuffer only while a pack is on.
            if ("antimatter_shaders".equals(mod.getModId()) && rip.antimatter.shading.Shaders.installed()) continue;
            switch (mod.getModId()) {
                case "minecraft": case "mcp": case "FML": case "Forge": case "forge": case "antimatter": break;
                default:
                    Guard.off(Feature.DIRECT, "Other mods may need the game framebuffer");
                    Guard.off(Feature.PRESENT_DIRECT, "Other mods may need the game framebuffer");
                    return;
            }
        }
    }

    @Override public void injectData(Map<String, Object> data) {
        if (FMLLaunchHandler.side() != Side.CLIENT) return;
        File dir = (File) data.get("mcLocation");
        File root = dir == null ? new File(".") : dir;
        Config.load(new File(root, "config").toPath());
        if (!Feature.GL.on()) return;
        // Forge discovers mod IDs after the first rendering classes load. Check
        // only the published client filenames before choosing the GL redirects.
        File mods = new File(root, "mods");
        if (hasPixelmon8(mods) || hasPixelmon8(new File(mods, "1.12.2"))) {
            // Keep the same dependent renderers off as gl.state=false in Config.load.
            for (Feature f : new Feature[]{Feature.GL, Feature.BATCH, Feature.MODELS,
                    Feature.TERRAIN, Feature.WALK, Feature.FACES, Feature.CLOUDS}) {
                Guard.off(f, "Pixelmon needs native OpenGL matrices for starter selection");
            }
        }
    }

    private static boolean hasPixelmon8(File directory) {
        File[] jars = directory.listFiles((parent, name) -> {
            String file = name.toLowerCase(java.util.Locale.ROOT);
            return file.startsWith("pixelmon-1.12.2-8.") && file.endsWith(".jar");
        });
        if (jars != null) for (File jar : jars) if (jar.isFile()) return true;
        return false;
    }
}
