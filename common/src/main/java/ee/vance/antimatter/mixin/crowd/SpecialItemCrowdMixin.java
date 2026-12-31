package ee.vance.antimatter.mixin.crowd;

import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.crowd.Crowd;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shields, tridents, chests, skulls and banners as items share one set of models with the game thread. */
@Mixin(value = BlockEntityWithoutLevelRenderer.class, priority = 1300)
abstract class SpecialItemCrowdMixin {
    @Inject(method = "renderByItem", at = @At("HEAD"), cancellable = true)
    private void antimatter$notHere(ItemStack stack, ItemDisplayContext context, PoseStack poses, MultiBufferSource buffers, int light, int overlay, CallbackInfo ci) {
        if (Crowd.bail()) ci.cancel();
    }
}
