package ee.vance.antimatter.mixin.simcollide;

import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.LevelEntityGetterAdapter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** sim.collide: the section storage behind a level's entity getter. */
@Mixin(LevelEntityGetterAdapter.class)
public interface LevelEntityGetterAdapterAccess {
    @Accessor("sectionStorage")
    EntitySectionStorage<?> am$sectionStorage();
}
