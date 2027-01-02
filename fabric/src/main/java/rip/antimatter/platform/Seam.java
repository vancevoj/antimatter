package rip.antimatter.platform;

import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** The few places where the editions must ask their platform. This one: Fabric on Minecraft 26.x, whose game code is Mojang's own. */
public final class Seam {
    private Seam() {
    }

    public static void modRoots(Consumer<Path> out, Consumer<String> unreadable) {
        for (var m : FabricLoader.getInstance().getAllMods()) if (!m.getMetadata().getType().equals("builtin")) m.getRootPaths().forEach(out);
    }

    public static void modPackages(BiConsumer<String, java.util.Set<String>> out) {
    }

    /** Fabric API's own hooks call its listeners where the game does something; they do not replace what is there. */
    public static boolean knownPatch(String patch) {
        return patch.startsWith("net.fabricmc.fabric.");
    }

    /** Modded models can submit geometry outside the normal quad list. */
    public static boolean plainModel(net.minecraft.client.renderer.block.dispatch.BlockStateModel m) {
        return !FabricLoader.getInstance().isModLoaded("fabric-renderer-api-v1")
                && m.getClass().getName().startsWith("net.minecraft.");
    }
}
