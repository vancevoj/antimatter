package ee.vance.antimatter.platform;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.fml.loading.LoadingModList;

import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** The few places where the editions must ask their platform. This one: Forge. */
public final class Seam {
    /** Forge keeps Minecraft's corner shadows, which look one block further out than the corner. */
    public static final boolean CORNERS_BEYOND = true;
    /** Light and normals stored in a model's own vertices count. */
    public static final boolean MODEL_LIGHT = true;
    /** This version adds the two flow offsets before the sprite center. */
    public static final boolean MOJANG_SUMS = true;

    private Seam() {
    }

    public static void modRoots(Consumer<Path> out, Consumer<String> unreadable) {
        for (var f : LoadingModList.get().getModFiles()) {
            try {
                out.accept(f.getFile().getSecureJar().getRootPath());
            } catch (Throwable t) {
                unreadable.accept(f.getFile().getFileName());
            }
        }
    }

    public static void modPackages(BiConsumer<String, java.util.Set<String>> out) {
        for (var f : LoadingModList.get().getModFiles()) {
            try {
                var packages = f.getFile().getSecureJar().getPackages();
                for (var mod : f.getMods()) out.accept(mod.getModId(), packages);
            } catch (Throwable ignored) {
            }
        }
    }

    public static void configScreen(net.neoforged.fml.ModContainer container) {
    }

    public static boolean knownPatch(String patch) {
        return false;
    }

    /** Other mods' models answer for themselves through the interface Forge gives every model. */
    public static boolean ownRenderer(BakedModel model) {
        return false;
    }

    public static Operation<SectionCompiler.Results> reference(SectionCompiler compiler, Operation<SectionCompiler.Results> running) {
        return running;
    }

    public static boolean ownFluid(FluidState f) {
        return false;
    }
}
