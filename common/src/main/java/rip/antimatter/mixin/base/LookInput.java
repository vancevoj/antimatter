package rip.antimatter.mixin.base;

import rip.antimatter.frame.MouseHooks;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.util.MouseHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(EntityRenderer.class)
abstract class LookInput {
    @Redirect(method = "updateCameraAndRender", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/MouseHelper;mouseXYChange()V"))
    private void am$poll(MouseHelper input) { MouseHooks.poll(input); }

    @Redirect(method = "updateCameraAndRender", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/entity/EntityClientPlayerMP;setAngles(FF)V"))
    private void am$look(EntityClientPlayerMP player, float dx, float dy) { MouseHooks.turn(player, dx, dy); }
}
