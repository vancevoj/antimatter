package ee.vance.antimatter.mixin.simcollide;

import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** sim.collide: whether a block has collision at all (the default collision shape depends on nothing else). */
@Mixin(BlockBehaviour.class)
public interface BlockBehaviourAccess {
    @Accessor("hasCollision")
    boolean am$hasCollision();
}
