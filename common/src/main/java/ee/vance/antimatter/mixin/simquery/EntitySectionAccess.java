package ee.vance.antimatter.mixin.simquery;

import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.level.entity.EntitySection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read access to a section's entity storage (sim.entityQuery). */
@Mixin(EntitySection.class)
public interface EntitySectionAccess<T> {
    @Accessor("storage")
    ClassInstanceMultiMap<T> am$storage();
}
