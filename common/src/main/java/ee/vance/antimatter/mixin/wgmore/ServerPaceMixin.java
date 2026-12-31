package ee.vance.antimatter.mixin.wgmore;

import ee.vance.antimatter.worldgen.MoreAtOnce;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class ServerPaceMixin {
    @Shadow
    public abstract float getAverageTickTime();

    @Inject(method = "tickServer", at = @At("RETURN"))
    private void antimatter$pace(CallbackInfo ci) {
        MoreAtOnce.tick(Math.round(getAverageTickTime() * 1_000_000.0));
    }
}
