package rip.antimatter.sim;

import net.minecraft.entity.Entity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.inventory.IInventory;

/** A chunk section retains just the last type lookup, invalidated on a list change. */
public final class Entities extends ArrayList<Entity> {
    private int checked=-1, indexed=-1;
    private boolean empty;
    private Class<?> type;
    private List<Entity> matches;
    @Override public Entity set(int index,Entity e) {
        checked=indexed=-1;
        return super.set(index,e);
    }
    public boolean noInventory() {
        if (checked!=modCount) {
            empty=true;
            for (int i=0;i<size();i++) if (get(i) instanceof IInventory) { empty=false; break; }
            checked=modCount;
        }
        return empty;
    }
    public List<Entity> ofType(Class<?> requested) {
        if (requested==Entity.class || size()<6) return this;
        if (indexed!=modCount || requested!=type) {
            List<Entity> next=new ArrayList<>();
            for (int i=0;i<size();i++) if (requested.isInstance(get(i))) next.add(get(i));
            matches=next;
            indexed=modCount;
            type=requested;
        }
        return matches;
    }

    /** Forge allows entities to extend the query radius. Read that live value when available. */
    public static final class Radius {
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
