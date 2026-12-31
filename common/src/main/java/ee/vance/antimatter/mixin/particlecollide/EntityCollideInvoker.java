package ee.vance.antimatter.mixin.particlecollide;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/** Vanilla's own axis-by-axis resolution of the shapes a particle's box meets. */
@Mixin(Entity.class)
public interface EntityCollideInvoker {
    @Invoker("collideWithShapes")
    static Vec3 antimatter$collideWithShapes(Vec3 deltaMovement, AABB entityBB, List<VoxelShape> shapes) {
        throw new AssertionError();
    }
}
