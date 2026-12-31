package ee.vance.antimatter.mixin.tickspread;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.frame.TickSpread;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** frame.tickSpread: see {@link TickSpread}. */
@Mixin(Minecraft.class)
abstract class TickSpreadMixin {
    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/model/sprite/AtlasManager;tick()V"))
    private void antimatter$texturesLater(AtlasManager atlases, Operation<Void> tick) {
        if (!TickSpread.later(() -> tick.call(atlases))) tick.call(atlases);
    }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;renderFrame(Z)V"))
    private void antimatter$waiting(boolean advance, CallbackInfo ci) {
        TickSpread.frame();
    }
}
