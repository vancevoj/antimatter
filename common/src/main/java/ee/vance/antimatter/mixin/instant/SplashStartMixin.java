package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.start.Start;
import net.minecraft.client.gui.components.SplashRenderer;
import net.minecraft.client.resources.SplashManager;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The first title screen keeps the yellow line that is already to be seen. */
@Mixin(SplashManager.class)
abstract class SplashStartMixin {
    @Inject(method = "getSplash", at = @At("HEAD"), cancellable = true)
    private void antimatter$same(CallbackInfoReturnable<SplashRenderer> ci) {
        String s = Start.splash();
        if (s != null) ci.setReturnValue(new SplashRenderer(Component.literal(s).withStyle(t -> t.withColor(-256))));
    }
}
