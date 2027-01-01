package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.gui.VideoSettings;
import ee.vance.antimatter.loop.FpsCap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Shadow public abstract int getLimitFramerate();

    /** The game waits only for limits below 260. All but 260 itself is one now. */
    @Inject(method = "isFramerateLimitBelowMax", at = @At("HEAD"), cancellable = true)
    private void am$limit(CallbackInfoReturnable<Boolean> ci) { ci.setReturnValue(FpsCap.limits(getLimitFramerate())); }

    /** Our page where the game opens its own. */
    @ModifyVariable(method = "displayGuiScreen", at = @At("HEAD"), argsOnly = true)
    private GuiScreen am$settings(GuiScreen s) {
        return s != null && s.getClass() == GuiVideoSettings.class && Feature.SETTINGS.on() ? new VideoSettings(((GuiVideoSettings) s).parentGuiScreen) : s;
    }
}
