package ee.vance.antimatter.platform;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * What only the loader knows about other mods and the drawing of entities. This one: Fabric. Layers that mods add are
 * found in the renderers themselves; here are the events Fabric API asks while a living entity is drawn, and items
 * with a drawing of their own when they are worn.
 */
final class Ears {
    /** Every event of LivingEntityFeatureRenderEvents, by its name. */
    private static final List<Field> EVENTS = new ArrayList<>();
    private static final boolean UNREADABLE;

    static {
        boolean bad = false;
        if (FabricLoader.getInstance().isModLoaded("fabric-rendering-v1")) {
            try {
                for (Field f : Class.forName("net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRenderEvents").getFields()) if (Modifier.isStatic(f.getModifiers())) EVENTS.add(f);
                for (Field f : EVENTS) listeners(f);
            } catch (ReflectiveOperationException | RuntimeException otherVersion) {
                bad = true;
            }
        }
        UNREADABLE = bad;
    }

    private Ears() {
    }

    /** The listeners an event of Fabric API holds in an array. */
    private static Object listeners(Field event) throws ReflectiveOperationException {
        Object e = event.get(null);
        for (Class<?> c = e.getClass(); c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !f.getType().isArray() || f.getType().getComponentType().isPrimitive()) continue;
                f.setAccessible(true);
                Object a = f.get(e);
                if (a != null) return a;
            }
        }
        throw new NoSuchFieldException("listeners of " + event.getName());
    }

    static String listener(EntityRenderer<?, ?> r) {
        if (!(r instanceof LivingEntityRenderer<?, ?, ?>)) return null;
        if (UNREADABLE) return "somebody may listen";
        try {
            for (Field f : EVENTS) {
                if (f.getName().contains("CAPE") && !(r instanceof AvatarRenderer<?>)) continue;
                Object a = listeners(f);
                for (int i = 0; i < Array.getLength(a); i++) if (!Others.known(Array.get(a, i).getClass().getName())) return Array.get(a, i).getClass().getName();
            }
            return null;
        } catch (ReflectiveOperationException e) {
            return "somebody may listen";
        }
    }

    static int stamp() {
        int n = 0;
        try {
            for (Field f : EVENTS) n = n * 31 + Array.getLength(listeners(f));
        } catch (ReflectiveOperationException e) {
            return -1;
        }
        return n;
    }

    /** Fabric API lets a mod draw what somebody wears; which items that are is not public, so everything that is not the game's own counts. */
    static boolean draws(ItemStack worn) {
        return !BuiltInRegistries.ITEM.getKey(worn.getItem()).getNamespace().equals("minecraft");
    }

    static boolean marked(EntityRenderState s) {
        return false;
    }
}
