package ee.vance.antimatter.mixin.simcollide;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** sim.collide: the section map and the sorted section keys. */
@Mixin(EntitySectionStorage.class)
public interface EntitySectionStorageAccess {
    @Accessor("sections")
    Long2ObjectMap<EntitySection<?>> am$sections();

    @Accessor("sectionIds")
    LongSortedSet am$sectionIds();
}
