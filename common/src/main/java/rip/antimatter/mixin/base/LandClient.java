package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import rip.antimatter.land.Land;
import net.minecraft.client.multiplayer.WorldClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldClient.class)
abstract class LandClient {
    @Inject(method = "doPreChunk", at = @At("HEAD"))
    private void am$beforeUnload(int x, int z, boolean load, CallbackInfo ci) {
        if (!load && Feature.DISTANT_LAND.on()) Land.leaving((WorldClient) (Object) this, x, z);
    }
}
