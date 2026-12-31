package ee.vance.antimatter.mixin.prewarm;

import ee.vance.antimatter.gui.Prewarm;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.CreativeModeTabs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ui.prewarm: see {@link Prewarm}. */
@Mixin(CreativeModeTabs.class)
abstract class CreativeTabsMixin {
    @Inject(method = "tryRebuildTabContents", at = @At("HEAD"))
    private static void antimatter$prepared(FeatureFlagSet features, boolean operator, HolderLookup.Provider lookup, CallbackInfoReturnable<Boolean> cir) {
        Prewarm.finish();
    }
}
