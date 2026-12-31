package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.gui.VideoSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    /** Our page where the game opens its own. */
    @ModifyVariable(method = "displayGuiScreen", at = @At("HEAD"), argsOnly = true)
    private GuiScreen am$settings(GuiScreen s) {
        return s != null && s.getClass() == GuiVideoSettings.class && Feature.SETTINGS.on() ? new VideoSettings(((GuiVideoSettings) s).parentGuiScreen) : s;
    }
}
