package ee.vance.antimatter.mixin.wgfeat;

import ee.vance.antimatter.worldgen.RegionGate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A step that reads past the chunks it may write (the game warns its own developers there): the gate reckons with it from now on. */
@Mixin(WorldGenRegion.class)
public abstract class FarReadMixin {
    @Shadow @Final private ServerLevel level;
    @Shadow @Final private int centerChunkX;
    @Shadow @Final private int centerChunkZ;

    @Inject(method = "warnIfReadOutsideWriteZone", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/DevUtil;logAndPauseIfInIde(Ljava/lang/String;)V"))
    private void antimatter$farRead(int chunkX, int chunkZ, CallbackInfo ci) {
        RegionGate.of(this.level).farRead(Math.max(Math.abs(this.centerChunkX - chunkX), Math.abs(this.centerChunkZ - chunkZ)));
    }
}
