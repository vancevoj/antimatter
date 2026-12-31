package ee.vance.antimatter.platform;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** The few places where the editions must ask their platform. This one: Fabric, whose game code is Mojang's own. */
public final class Seam {
    public static final boolean CORNERS_BEYOND = true;
    public static final boolean MODEL_LIGHT = false;
    public static final boolean MOJANG_SUMS = true;

    /** Fabric API's chunk renderer. Without it nothing draws models in ways of its own. */
    private static final boolean INDIGO = FabricLoader.getInstance().isModLoaded("fabric-renderer-indigo");
    /** {@code FabricBakedModel.isVanillaAdapter}, public API of Fabric's renderer interface. */
    private static final MethodHandle PLAIN_MODEL = plainModel();

    private Seam() {
    }

    private static MethodHandle plainModel() {
        if (!FabricLoader.getInstance().isModLoaded("fabric-renderer-api-v1")) return null;
        try {
            return MethodHandles.publicLookup().findVirtual(BakedModel.class, "isVanillaAdapter", MethodType.methodType(boolean.class));
        } catch (ReflectiveOperationException unknownVersion) {
            return null;
        }
    }

    public static boolean customGeometry(BlockModel m) {
        return false;
    }

    public static void modRoots(Consumer<Path> out, Consumer<String> unreadable) {
        for (var m : FabricLoader.getInstance().getAllMods()) if (!m.getMetadata().getType().equals("builtin")) m.getRootPaths().forEach(out);
    }

    public static void modPackages(BiConsumer<String, java.util.Set<String>> out) {
    }

    public static void configScreen(net.neoforged.fml.ModContainer container) {
    }

    /** Fabric API's own hooks: with no models of that renderer in a section its result is vanilla's, and the others go to it. */
    public static boolean knownPatch(String patch) {
        return patch.startsWith("net.fabricmc.fabric.");
    }

    public static boolean ownRenderer(BakedModel model) {
        if (PLAIN_MODEL == null) return false;
        try {
            return !(boolean) PLAIN_MODEL.invokeExact(model);
        } catch (Throwable t) {
            return true;
        }
    }

    public static boolean ownFluid(FluidState f) {
        var t = f.getType();
        return t != Fluids.WATER && t != Fluids.FLOWING_WATER && t != Fluids.LAVA && t != Fluids.FLOWING_LAVA;
    }

    /** Fabric API lights blocks a little differently from Minecraft. We build Minecraft's look, so that is what counts. */
    public static Operation<SectionCompiler.Results> reference(SectionCompiler compiler, Operation<SectionCompiler.Results> running) {
        return INDIGO ? ee.vance.antimatter.fabric.PureCompile.of(compiler, running) : running;
    }
}
