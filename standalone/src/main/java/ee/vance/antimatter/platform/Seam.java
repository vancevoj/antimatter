package ee.vance.antimatter.platform;

import net.minecraft.client.renderer.block.model.BlockModel;

import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** The few places where the editions must ask their platform. This one: no mod loader. */
public final class Seam {
    /** Plain Minecraft looks one block further out than the corner (MC-43968); this edition looks exactly like it. */
    public static final boolean CORNERS_BEYOND = true;
    /** Plain Minecraft ignores light, normals and transparency stored in a model's own vertices. */
    public static final boolean MODEL_LIGHT = false;

    /** Mojang's own order of additions in the fluid code (NeoForge's recompiled copy rounds the last bit differently). */
    public static final boolean MOJANG_SUMS = true;

    private Seam() {
    }

    public static boolean customGeometry(BlockModel m) {
        return false;
    }

    public static void modRoots(Consumer<Path> out, Consumer<String> unreadable) {
    }

    public static void modPackages(BiConsumer<String, java.util.Set<String>> out) {
    }

    /** There is no mods list: the settings live in Video Settings. */
    public static void configScreen(net.neoforged.fml.ModContainer container) {
    }

    /** The model draws through a renderer of its own that only the loader's chunk building knows. */
    public static boolean ownRenderer(net.minecraft.client.resources.model.BakedModel model) {
        return false;
    }

    /** The compile a fast one is compared with. */
    public static com.llamalad7.mixinextras.injector.wrapoperation.Operation<net.minecraft.client.renderer.chunk.SectionCompiler.Results> reference(
            net.minecraft.client.renderer.chunk.SectionCompiler compiler, com.llamalad7.mixinextras.injector.wrapoperation.Operation<net.minecraft.client.renderer.chunk.SectionCompiler.Results> running) {
        return running;
    }

    /** A fluid drawn by another mod's own code. */
    public static boolean ownFluid(net.minecraft.world.level.material.FluidState fluid) {
        return false;
    }
}
