package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.early.InstantWindow;
import net.minecraft.core.MappedRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MappedRegistry.class)
abstract class RegistryStart {
    @Inject(method = "registerMapping", at = @At("HEAD"), require = 0)
    private void antimatter$poll(CallbackInfoReturnable<?> ci) {
        InstantWindow.pulse();
    }
}
