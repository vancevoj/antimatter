package ee.vance.antimatter.mixin.oledthings;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.oled.OledBlockEntities;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Client block entity ticks whose ticker would change nothing are not run (see {@link OledBlockEntities}). */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
public abstract class BoundTickingOledMixin {
    @Shadow
    @Final
    private BlockEntity blockEntity;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void antimatter$oledIdle(CallbackInfo ci) {
        if (Feature.OLED_ENTITIES.on() && OledBlockEntities.idle(blockEntity)) {
            ci.cancel();
        }
    }
}
