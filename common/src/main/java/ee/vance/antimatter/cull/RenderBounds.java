package ee.vance.antimatter.cull;

import java.lang.reflect.Method;
import java.util.Arrays;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

/** Recognize the vanilla visibility tests by signature, including in remapped clients.
 * A renderer with its own test may draw outside the ordinary box. */
final class RenderBounds {
    private RenderBounds() { }

    private static Class<?> owner(Class<?> type, Class<?> base, Class<?> result, Class<?>... args)
            throws ReflectiveOperationException {
        String name = null;
        for (Method candidate : base.getDeclaredMethods()) {
            if (candidate.getReturnType() != result || !Arrays.equals(args, candidate.getParameterTypes())) continue;
            if (name != null) return null;
            name = candidate.getName();
        }
        return name == null ? null : type.getMethod(name, args).getDeclaringClass();
    }

    static final ClassValue<Boolean> ORDINARY = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                Class<?> test = owner(type, EntityRenderer.class, boolean.class, Entity.class,
                        Frustum.class, double.class, double.class, double.class);
                // MobRenderer adds the leash holder to the test. The caller leaves
                // every leashed mob alone. Keep unfamiliar mob renderers out as well.
                return test == EntityRenderer.class || test == MobRenderer.class
                        && type.getPackageName().equals(MobRenderer.class.getPackageName());
            } catch (ReflectiveOperationException | LinkageError | SecurityException ex) {
                return false;
            }
        }
    };

    static final ClassValue<Boolean> STANDARD_RANGE = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                Class<?> base = BlockEntityRenderer.class;
                return owner(type, base, int.class) == base
                        && owner(type, base, boolean.class, BlockEntity.class, Vec3.class) == base;
            } catch (ReflectiveOperationException | LinkageError | SecurityException ex) {
                return false;
            }
        }
    };
}
