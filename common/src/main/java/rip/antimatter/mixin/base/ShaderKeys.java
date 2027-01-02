package rip.antimatter.mixin.base;

import rip.antimatter.shading.Shortcuts;
import net.minecraft.client.settings.GameSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameSettings.class)
abstract class ShaderKeys {
    @Inject(method = "loadOptions", at = @At("HEAD"))
    private void am$keys(CallbackInfo ci) { Shortcuts.add((GameSettings) (Object) this);
        rip.antimatter.client.Zoom.add((GameSettings) (Object) this);
    }
}
