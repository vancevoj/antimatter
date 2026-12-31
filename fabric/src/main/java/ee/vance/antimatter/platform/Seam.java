package ee.vance.antimatter.platform;

import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** The few places where the editions must ask their platform. This one: Fabric on Minecraft 26.x, whose game code is Mojang's own. */
public final class Seam {
    /** Our own section compiler (package mesher) is on by itself here: the same bytes as the compiler next to it, with and without Fabric API. */
    public static final boolean OWN_SECTIONS = true;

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

    /** Every face of the model comes from {@code collectParts} and {@code getQuads}: we may read it instead of asking the loader's renderer. Not cheap, keep the answer per block state. */
    public static boolean plainModel(net.minecraft.client.renderer.block.dispatch.BlockStateModel m) {
        return ee.vance.antimatter.fabric.Meshes.plain(m);
    }

    /** The fluid looks the way the game draws it with its {@code FluidModel}. Keep the answer per fluid. */
    public static boolean plainFluid(net.minecraft.world.level.material.Fluid f) {
        return !ee.vance.antimatter.fabric.Meshes.FLUIDS || ee.vance.antimatter.fabric.FluidLooks.plain(f);
    }

    /** Fluids show their overlay texture at the sides of this block ({@code game}: what the game says). */
    public static boolean fluidOverlay(net.minecraft.world.level.block.Block b, boolean game) {
        return ee.vance.antimatter.fabric.Meshes.FLUIDS ? ee.vance.antimatter.fabric.FluidLooks.overlay(b) : game;
    }

    /** What a section of our own building is compared with: the game's code as Mojang wrote it. {@code running} is the compiler in use, which a loader or a mod may have changed. */
    public static java.util.function.Supplier<net.minecraft.client.renderer.chunk.SectionCompiler.Results> reference(net.minecraft.client.renderer.chunk.SectionCompiler owner, net.minecraft.core.SectionPos at,
            net.minecraft.client.renderer.chunk.RenderSectionRegion region, com.mojang.blaze3d.vertex.VertexSorting sorting, net.minecraft.client.renderer.SectionBufferBuilderPack buffers,
            java.util.function.Supplier<net.minecraft.client.renderer.chunk.SectionCompiler.Results> running) {
        return ee.vance.antimatter.fabric.Meshes.HERE ? ee.vance.antimatter.fabric.PureSections.of(owner, at, region, sorting, buffers, running) : running;
    }
}
