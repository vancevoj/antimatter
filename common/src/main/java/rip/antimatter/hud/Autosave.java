package rip.antimatter.hud;

import rip.antimatter.early.GameOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;

/** Only the integrated world publishes a save event. Never indicate saving on a remote world. */
public final class Autosave {
    private static volatile long until;
    private Autosave() {}
    public static void begin() { until = System.nanoTime() + 30000000000L; }
    public static void end() { until = System.nanoTime() + 700000000L; }
    public static void draw() {
        long deadline = until;
        if (deadline == 0) return;
        long left = deadline - System.nanoTime();
        if (left <= 0) { if (until == deadline) until = 0; return; }
        Minecraft mc = Minecraft.getMinecraft();
        if (!mc.isSingleplayer() || !GameOptions.flag("showAutosaveIndicator", true)) return;
        int alpha = (int) Math.min(255, left / 1700000L);
        if (alpha < 9) return;
        String label = "Saving world";
        ScaledResolution resolution = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        mc.fontRendererObj.drawStringWithShadow(label, resolution.getScaledWidth() - mc.fontRendererObj.getStringWidth(label) - 5,
                resolution.getScaledHeight() - 14, (alpha << 24) | 0xffffff);
    }
}
