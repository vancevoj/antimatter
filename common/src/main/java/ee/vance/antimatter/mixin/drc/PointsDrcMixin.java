package ee.vance.antimatter.mixin.drc;

import ee.vance.antimatter.drc.Drc;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Present point before each entity is drawn (GL idle between entities: renderers only fill CPU buffers). */
@Mixin(LevelRenderer.class)
abstract class PointsDrcMixin {
    @Inject(method = "renderEntity", at = @At("HEAD"))
    private void antimatter$drcPoint(net.minecraft.world.entity.Entity entity, double camX, double camY, double camZ, float partialTick,
                                     com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource buffers,
                                     CallbackInfo ci) {
        Drc.point();
        ee.vance.antimatter.fg.FrameGen.onEntity(entity, camX, camY, camZ, partialTick);
    }
}
