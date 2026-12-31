package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.crowd.Crowd;
import net.minecraft.client.model.HierarchicalModel;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The one thing vanilla's entity models share: a scratch vector. */
@Mixin(HierarchicalModel.class)
abstract class AnimationCrowdMixin {
    @ModifyExpressionValue(method = {"lambda$animate$2", "animateWalk", "applyStatic"},
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/model/HierarchicalModel;ANIMATION_VECTOR_CACHE:Lorg/joml/Vector3f;"), require = 3)
    private Vector3f antimatter$ownVector(Vector3f shared) {
        return Crowd.scratch(shared);
    }
}
