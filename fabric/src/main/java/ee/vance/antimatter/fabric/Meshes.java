package ee.vance.antimatter.fabric;

import net.fabricmc.fabric.api.client.renderer.v1.render.FabricOrderedSubmitNodeCollector;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.renderer.block.dispatch.WeightedVariants;
import net.minecraft.client.renderer.block.dispatch.multipart.MultiPartModel;
import net.minecraft.client.resources.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;

import java.lang.reflect.Field;
import java.util.List;

/** Fabric API's renderer interface lets a model bring faces of its own kind (a mesh) next to Minecraft's. */
public final class Meshes {
    /** Whether Fabric API's renderer interface is there at all. Its classes may only be touched then. */
    public static final boolean HERE = FabricLoader.getInstance().isModLoaded("fabric-renderer-api-v1");

    /** The same for its fluid looks (FluidLooks). */
    public static final boolean FLUIDS = FabricLoader.getInstance().isModLoaded("fabric-rendering-fluids-v1");

    private Meshes() {
    }

    /** Only faces Minecraft itself knows: what {@code getQuads} says is all there is. */
    public static boolean plain(List<BlockStateModelPart> parts) {
        if (HERE) for (int i = 0, n = parts.size(); i < n; i++) if (!plain(parts.get(i))) return false;
        return true;
    }

    public static boolean plain(BlockStateModelPart part) {
        return !HERE || part.getClass() == SimpleModelWrapper.class && ((SimpleModelWrapper) part).quads().getClass() == QuadCollection.class;
    }

    public static FabricOrderedSubmitNodeCollector fabric(OrderedSubmitNodeCollector c) {
        return (FabricOrderedSubmitNodeCollector) c;
    }

    /** The model and everything inside it is the game's own kind. A mod's model may bring its faces through Fabric API's {@code emitQuads} only. */
    @SuppressWarnings("unchecked")
    public static boolean plain(BlockStateModel m) {
        if (!HERE) return true;
        try {
            if (m instanceof SingleVariant) return m.getClass() == SingleVariant.class && plain((BlockStateModelPart) get(SINGLE, m));
            if (m.getClass() == WeightedVariants.class) {
                for (Weighted<?> w : ((WeightedList<?>) get(WEIGHTED, m)).unwrap()) if (!plain((BlockStateModel) w.value())) return false;
                return true;
            }
            if (m.getClass() == MultiPartModel.class) {
                for (MultiPartModel.Selector<?> s : (List<MultiPartModel.Selector<?>>) get(SELECTORS, get(SHARED, m))) if (!plain((BlockStateModel) s.model())) return false;
                return true;
            }
        } catch (ReflectiveOperationException | RuntimeException unknown) {
            if (!said) ee.vance.antimatter.core.Log.warn("A block model could not be looked into, Fabric's renderer draws it: " + unknown);
            said = true;
        }
        return false;
    }

    private static boolean said;
    private static final Field SINGLE = field(SingleVariant.class, "model"), WEIGHTED = field(WeightedVariants.class, "list"), SHARED = field(MultiPartModel.class, "shared"), SELECTORS = SHARED == null ? null : field(SHARED.getType(), "selectors");

    private static Field field(Class<?> c, String name) {
        try {
            Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static Object get(Field f, Object o) throws ReflectiveOperationException {
        if (f == null) throw new NoSuchFieldException(o.getClass().getName());
        return f.get(o);
    }
}
