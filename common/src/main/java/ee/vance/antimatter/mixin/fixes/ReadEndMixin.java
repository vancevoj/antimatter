package ee.vance.antimatter.mixin.fixes;

import ee.vance.antimatter.lane.Lane;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The one place in a frame where everything has been read and nothing is drawn yet; with or without a drawing thread. */
@Mixin(Minecraft.class)
abstract class ReadEndMixin {
    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;executePendingTasks()V"))
    private void antimatter$read(boolean advance, CallbackInfo ci) {
        Lane.meet();
    }
}
