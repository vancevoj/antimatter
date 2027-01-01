package ee.vance.antimatter.mixin.shading;

import ee.vance.antimatter.shading.Shaders;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class CloseMixin {
    @Inject(method = {"loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;Ljava/lang/String;)V", "shutdownMinecraftApplet"}, at = @At("HEAD"))
    private void am$close(CallbackInfo ci) { Shaders.close(); }
}
