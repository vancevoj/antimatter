package ee.vance.antimatter.mixin.crowd;

import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.crowd.Crowd;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Text may need a new glyph on the graphics card: only the game thread draws it. Applied last, so it runs first. */
@Mixin(value = EntityRenderer.class, priority = 1300)
abstract class NameTagCrowdMixin {
    @Inject(method = "renderNameTag", at = @At("HEAD"), cancellable = true)
    private void antimatter$notHere(Entity entity, Component name, PoseStack poses, MultiBufferSource buffers, int light, float partial, CallbackInfo ci) {
        if (Crowd.bail()) ci.cancel();
    }
}
