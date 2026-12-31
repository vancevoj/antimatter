package ee.vance.antimatter.mixin.terrain;

import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.modern.Fog;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.EnergySwirlLayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The glow of charged creepers and armoured withers brightens even full fog. */
@Mixin(EnergySwirlLayer.class)
abstract class GlowFogMixin<S extends EntityRenderState> {
    @Shadow
    protected abstract boolean isPowered(S state);

    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/EntityRenderState;FF)V", at = @At("HEAD"))
    private void antimatter$glow(PoseStack pose, SubmitNodeCollector nodes, int light, S state, float yRot, float xRot, CallbackInfo ci) {
        if (isPowered(state)) Fog.glow(state.distanceToCameraSq);
    }
}
