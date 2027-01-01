package ee.vance.antimatter.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;

/** Video settings that suit this computer: how far one can see is what costs most in this version. */
final class Device {
    private Device() {
    }

    static void apply(Minecraft mc) {
        int s = Hardware.strength();
        GameSettings o = mc.gameSettings;
        boolean far = o.renderDistanceChunks != (o.renderDistanceChunks = s == 0 ? 8 : 12);
        o.limitFramerate = 260;
        if (o.enableVsync) o.setOptionValue(GameSettings.Options.ENABLE_VSYNC, 1);
        o.particleSetting = s == 0 ? 1 : 0;
        o.entityShadows = s > 0;
        o.clouds = s == 0 ? 1 : 2;
        if (o.anaglyph) o.setOptionValue(GameSettings.Options.ANAGLYPH, 1);
        if (o.fancyGraphics != s > 0) o.setOptionValue(GameSettings.Options.GRAPHICS, 1);
        o.saveOptions();
        if (far && mc.renderGlobal != null) mc.renderGlobal.setDisplayListEntitiesDirty();
    }
}
