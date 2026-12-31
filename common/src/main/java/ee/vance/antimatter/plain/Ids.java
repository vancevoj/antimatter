package ee.vance.antimatter.plain;

import net.minecraft.nbt.NbtAccounter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTypeTest;

/** Static methods later versions have on their own classes (rules.txt puts them there). */
public final class Ids {
    private Ids() {
    }

    public static ResourceLocation fromNamespaceAndPath(String namespace, String path) { return new ResourceLocation(namespace, path); }
    public static ResourceLocation parse(String id) { return new ResourceLocation(id); }
    public static ResourceLocation withDefaultNamespace(String path) { return new ResourceLocation("minecraft", path); }
    public static NbtAccounter unlimitedHeap() { return NbtAccounter.UNLIMITED; }

    /** Red and blue change places. */
    public static int fromArgb32(int argb) { return argb & 0xFF00FF00 | (argb & 255) << 16 | argb >> 16 & 255; }

    /** Entities of exactly this class. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static EntityTypeTest forExactClass(Class type) {
        return new EntityTypeTest<Entity, Entity>() {
            @Override public Entity tryCast(Entity e) { return e.getClass() == type ? e : null; }
            @Override public Class<? extends Entity> getBaseClass() { return type; }
        };
    }
}
