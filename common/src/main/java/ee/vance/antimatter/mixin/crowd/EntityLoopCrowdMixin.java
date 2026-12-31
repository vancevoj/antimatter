package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.crowd.Crowd;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Applied before the other patches on this call, so inside them: whatever they decide about an entity still holds. */
@Mixin(value = LevelRenderer.class, priority = 900)
abstract class EntityLoopCrowdMixin {
    @WrapOperation(method = "renderEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void antimatter$crowd(EntityRenderDispatcher dispatcher, Entity entity, double x, double y, double z, float yaw, float pt,
                                  PoseStack pose, MultiBufferSource buffers, int light, Operation<Void> original) {
        if (!Crowd.take(dispatcher, entity, x, y, z, yaw, pt, pose, buffers, light)) original.call(dispatcher, entity, x, y, z, yaw, pt, pose, buffers, light);
    }
}
