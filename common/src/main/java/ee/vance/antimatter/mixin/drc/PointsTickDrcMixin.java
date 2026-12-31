package ee.vance.antimatter.mixin.drc;

import ee.vance.antimatter.drc.Drc;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Present points between entity and block entity ticks (no GL at all). The server thread passes straight through. */
@Mixin(Level.class)
abstract class PointsTickDrcMixin {
    @Inject(method = "guardEntityTick", at = @At("HEAD"))
    private void antimatter$drcEntityTick(CallbackInfo ci) {
        Drc.point();
    }

    @Inject(method = "tickBlockEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/TickingBlockEntity;tick()V"))
    private void antimatter$drcBlockEntityTick(CallbackInfo ci) {
        Drc.point();
    }
}
