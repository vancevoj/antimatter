package rip.antimatter.mixin.particlecollide;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.fx.ParticleCollide;
import net.minecraft.client.particle.Particle;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Particle collisions without the generic collision machinery (see {@link ParticleCollide}); same blocks, same result. */
@Mixin(Particle.class)
public abstract class ParticleCollideMixin {
    @WrapOperation(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;collideBoundingBox(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/world/level/Level;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 antimatter$collide(net.minecraft.world.entity.Entity entity, Vec3 vec, AABB box, Level level, List<VoxelShape> potentialHits, Operation<Vec3> original) {
        if (entity == null && potentialHits.isEmpty() && Feature.PARTICLE_COLLIDE.on()) {
            try {
                Vec3 r = ParticleCollide.collide(net.minecraft.world.phys.shapes.CollisionContext.empty(), vec, box, level);
                if (r != null) {
                    if (ParticleCollide.checkNext()) {
                        return ParticleCollide.checked(r, original.call(entity, vec, box, level, potentialHits));
                    }
                    return r;
                }
            } catch (Throwable t) {
                Guard.fail(Feature.PARTICLE_COLLIDE, t);
            }
        }
        return original.call(entity, vec, box, level, potentialHits);
    }
}
