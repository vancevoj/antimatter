package rip.antimatter.platform;

import rip.antimatter.neo.Loader;

import java.nio.file.Path;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** The few places where the editions must ask their platform. This one: NeoForge, Minecraft 26.x. */
public final class Seam {
    /** Our own section compiler (package mesher) is on by itself here: the same bytes as NeoForge's own compiler, its light included. */
    public static final boolean OWN_SECTIONS = true;

    private Seam() {
    }

    public static void modRoots(Consumer<Path> out, Consumer<String> unreadable) {
        Loader.roots(out, unreadable);
    }

    public static void modPackages(BiConsumer<String, Set<String>> out) {
        Loader.packages(out);
    }

    /** A patch of the loader itself on chunk building that this edition accounts for. */
    public static boolean knownPatch(String patch) {
        return patch.startsWith("net.neoforged.neoforge.");
    }

    /** Every face of the model comes from {@code collectParts} and {@code getQuads}, the same wherever the block stands. Not cheap, keep the answer per block state. */
    public static boolean plainModel(net.minecraft.client.renderer.block.dispatch.BlockStateModel m) {
        return rip.antimatter.neo.Models.plain(m);
    }
}
