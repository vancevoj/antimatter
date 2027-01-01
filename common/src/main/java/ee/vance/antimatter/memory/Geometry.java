package ee.vance.antimatter.memory;

import net.minecraft.client.renderer.block.model.BlockModel;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Forge adds a geometry context to vanilla models. Keep custom loaders in the original bake pass. */
final class Geometry {
    private static final Field DATA;
    private static final Method CUSTOM;

    static {
        Field data = null;
        Method custom = null;
        try {
            data = BlockModel.class.getField("customData");
            custom = data.getType().getMethod("hasCustomGeometry");
        } catch (ReflectiveOperationException ignored) {
            // Unmodified models have no geometry context.
        }
        DATA = data;
        CUSTOM = custom;
    }

    static boolean custom(BlockModel model) {
        if (DATA == null) return false;
        if (CUSTOM == null) return true;
        try {
            return !Boolean.FALSE.equals(CUSTOM.invoke(DATA.get(model)));
        } catch (ReflectiveOperationException unavailable) {
            return true;
        }
    }

    private Geometry() {}
}
