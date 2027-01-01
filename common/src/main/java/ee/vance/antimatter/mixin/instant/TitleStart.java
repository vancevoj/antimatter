package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.early.InstantWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(TitleScreen.class)
abstract class TitleStart {
    @Shadow @Final @Mutable private boolean fading;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$shown(CallbackInfo ci) {
        if (InstantWindow.showing() && InstantWindow.frames() > 0) fading = false;
    }
}
