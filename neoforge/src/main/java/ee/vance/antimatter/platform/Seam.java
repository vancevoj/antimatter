package ee.vance.antimatter.platform;

import ee.vance.antimatter.neo.Loader;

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
        return ee.vance.antimatter.neo.Models.plain(m);
    }

    /** Fluids show their overlay texture at the sides of this block ({@code game}: what the game says). Blocks that answer NeoForge themselves are not plain (neo/Models). */
    public static boolean fluidOverlay(net.minecraft.world.level.block.Block b, boolean game) {
        return game;
    }

    /** What a section of our own building is compared with. NeoForge changes the game's compiler itself, so it is the one in use. */
    public static java.util.function.Supplier<net.minecraft.client.renderer.chunk.SectionCompiler.Results> reference(net.minecraft.client.renderer.chunk.SectionCompiler owner, net.minecraft.core.SectionPos at,
            net.minecraft.client.renderer.chunk.RenderSectionRegion region, com.mojang.blaze3d.vertex.VertexSorting sorting, net.minecraft.client.renderer.SectionBufferBuilderPack buffers,
            java.util.function.Supplier<net.minecraft.client.renderer.chunk.SectionCompiler.Results> running) {
        return running;
    }
}
