package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.boot.InstantHome;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** An accessibility onboarding the player finished on the early screen is not shown again by the game. */
@Mixin(Minecraft.class)
public abstract class InstantOnboardingMixin {
    @Inject(method = "addInitialScreens", at = @At("HEAD"), require = 0)
    private void antimatter$onboardingDoneEarly(CallbackInfo ci) {
        InstantHome.beforeInitialScreens((Minecraft) (Object) this);
    }
}
