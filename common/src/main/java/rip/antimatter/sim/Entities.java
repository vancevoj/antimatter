package rip.antimatter.sim;

import net.minecraft.entity.Entity;
import net.minecraft.util.ClassInheritanceMultiMap;
import java.util.List;
import rip.antimatter.core.Feature;

public interface Entities {
    List<Entity> am$all();
    List<Entity> am$type(Class<?> type);
    boolean am$noInventory();

    /** Forge allows entities to extend the query radius. Read that live value when available. */
    final class Radius {
        private static final java.lang.reflect.Field field=field();
        private static java.lang.reflect.Field field() {
            try { return net.minecraft.world.World.class.getField("MAX_ENTITY_RADIUS"); }
            catch (Exception absent) { return null; }
        }
        public static double get() {
            try { return field==null ? 2 : field.getDouble(null); }
            catch (Exception unavailable) { return 2; }
        }
        private Radius() {}
    }
}
