package ee.vance.antimatter.mixin.oledthings;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.oled.OledEntities;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The per-entity render call of the world pass: name tag only for hidden entities, renderer tracking for side effects. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererEntityOledMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void antimatter$oledEntitiesFrame(CallbackInfo ci) {
        OledEntities.newFrame();
    }

    @WrapOperation(method = "renderEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void antimatter$oledEntity(EntityRenderDispatcher dispatcher, Entity entity, double x, double y, double z, float yaw, float pt,
                                       PoseStack pose, MultiBufferSource buffers, int light, Operation<Void> original) {
        if (!Feature.OLED_ENTITIES.on()) {
            original.call(dispatcher, entity, x, y, z, yaw, pt, pose, buffers, light);
            return;
        }
        if (OledEntities.tagOnly(entity)) {
            try {
                OledEntities.renderTagOnly(dispatcher, entity, x, y, z, yaw, pt, pose, buffers, light);
                return;
            } catch (Throwable t) {
                ee.vance.antimatter.core.Guard.fail(Feature.OLED_ENTITIES, t);
            }
        }
        OledEntities.beginRender(entity);
        try {
            original.call(dispatcher, entity, x, y, z, yaw, pt, pose, buffers, light);
        } finally {
            OledEntities.endRender();
        }
    }
}
