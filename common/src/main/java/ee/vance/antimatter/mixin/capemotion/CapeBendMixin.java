package ee.vance.antimatter.mixin.capemotion;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.capes.CapeHooks;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The stiff box of the cape gives way to the bent one. Everything around it stays the game's: who has a cape, its picture, its material. */
@Mixin(CapeLayer.class)
public abstract class CapeBendMixin {
    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;FFFFFF)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"), require = 0)
    private void antimatter$before(PoseStack poses, MultiBufferSource buffers, int light, AbstractClientPlayer player, float swing, float swingAmount, float partial,
                                   float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (Feature.CAPE_PHYSICS.on()) CapeHooks.before(poses);
    }

    @WrapWithCondition(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;FFFFFF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/PlayerModel;renderCloak(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;II)V"), require = 0)
    private boolean antimatter$stiff(PlayerModel<?> model, PoseStack poses, VertexConsumer out, int light, int overlay, @Local(argsOnly = true) AbstractClientPlayer player,
                                     @Local(argsOnly = true, ordinal = 2) float partial) {
        return !Feature.CAPE_PHYSICS.on() || !CapeHooks.draw(player, model, poses, out, light, overlay, partial);
    }
}
