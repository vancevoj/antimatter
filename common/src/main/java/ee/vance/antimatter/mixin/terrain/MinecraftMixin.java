package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.terrain.Land;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leaving a world never calls RenderGlobal.setWorldAndLoadRenderers(null) in this version. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Inject(method = "loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;Ljava/lang/String;)V", at = @At("HEAD"))
    private void am$unload(WorldClient world, String message, CallbackInfo ci) {
        if (world == null) Land.reset(0, null);
    }
}
