package ee.vance.antimatter.platform;

import net.minecraft.client.renderer.block.model.BlockModel;
import net.neoforged.fml.ModList;

import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** The few places where the editions (NeoForge, no mod loader, Fabric, Forge) must ask their platform. This one: NeoForge. */
public final class Seam {
    /** Corner shadows look at the block at the corner itself (NeoForge's fix of MC-43968), not one block further out. */
    public static final boolean CORNERS_BEYOND = false;
    /** Light, normals and transparency stored in a model's own vertices count. */
    public static final boolean MODEL_LIGHT = true;

    /** NeoForge's recompiled fluid code adds from left to right, Mojang's adds the last two first: the last bit differs. */
    public static final boolean MOJANG_SUMS = false;

    private Seam() {
    }

    /** Whether the model's shape comes from another mod's geometry loader. */
    public static boolean customGeometry(BlockModel m) {
        return m.customData.hasCustomGeometry();
    }

    /** The content root of every mod file. */
    public static void modRoots(Consumer<Path> out, Consumer<String> unreadable) {
        for (var f : ModList.get().getModFiles()) {
            try {
                out.accept(f.getFile().getSecureJar().getRootPath());
            } catch (Throwable t) {
                unreadable.accept(f.getFile().getFileName());
            }
        }
    }

    /** Every mod id with the Java packages of its file. */
    public static void modPackages(BiConsumer<String, java.util.Set<String>> out) {
        for (var file : ModList.get().getModFiles()) {
            try {
                var packages = file.getFile().getSecureJar().moduleDataProvider().descriptor().packages();
                for (var mod : file.getMods()) {
                    out.accept(mod.getModId(), packages);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** The settings button in the loader's mods list. */
    public static void configScreen(net.neoforged.fml.ModContainer container) {
        container.registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class,
                (mc, parent) -> ee.vance.antimatter.client.SettingsScreen.video(parent));
    }

    /** A patch of the loader itself on chunk building that this edition accounts for. */
    public static boolean knownPatch(String patch) {
        return false;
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
