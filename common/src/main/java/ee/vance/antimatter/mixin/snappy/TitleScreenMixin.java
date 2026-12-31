package ee.vance.antimatter.mixin.snappy;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The title screen fades its logo and buttons in over 2 s after loading. Show them at once. */
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin {
    @ModifyVariable(method = "<init>(ZLnet/minecraft/client/gui/components/LogoRenderer;)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static boolean antimatter$noFade(boolean fading) {
        return fading && !Feature.UI_SNAPPY.on();
    }
}
