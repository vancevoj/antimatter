package ee.vance.antimatter.mixin.simcollide;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.LevelEntityGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** sim.collide: the level's entity getter (protected in Level). */
@Mixin(Level.class)
public interface LevelEntitiesInvoker {
    @Invoker("getEntities")
    LevelEntityGetter<Entity> am$entityGetter();
}
