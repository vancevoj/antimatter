package rip.antimatter.early;

import rip.antimatter.client.InventoryDimming;
import rip.antimatter.core.Feature;
import rip.antimatter.visual.Effects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiOptionButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.GuiMainMenu;

/** Vanilla screens retain their hit boxes, bindings, subtitles, icons and font. */
public final class Theme {
    private static Surface surface;
    private static long last, transition;

    private Theme() {}
    private static Surface pen(Minecraft game) {
        if (surface == null) surface = new Surface();
        surface.begin(game);
        return surface;
    }
    public static void frame(int x, int y) {
        long now = System.nanoTime();
        if (now - last < 1000000L) return;
        last = now;
        Glow.frame(x, y, true);
    }
    public static boolean button(GuiButton b, Glow.State state, Minecraft mc, int x, int y, int width, int height, boolean hover) {
        if (!Feature.THEME_GAME.on() || (b.getClass() != GuiButton.class && b.getClass() != GuiOptionButton.class)
                || b.displayString == null || b.displayString.isEmpty()) return false;
        Surface p = pen(mc);
        try { Glow.button(p, state, x, y, width, height, b.displayString, b.enabled, hover && b.enabled); }
        finally { p.end(); }
        return true;
    }

    public static boolean background(GuiScreen screen) {
        Minecraft mc = Minecraft.getMinecraft();
        boolean inventory = screen instanceof GuiContainer;
        boolean world = mc.theWorld != null;
        boolean themed = Feature.THEME_GAME.on();
        int amount = Effects.blur(inventory);
        int shade = Effects.dimming();
        if (!world && !themed) return false;
        if (inventory && !themed && amount == 0 && shade == 50) return false;
        if (!inventory && !themed && amount == 0) return false;
        Surface p = pen(mc);
        try {
            if (world) p.blur(amount, mc.isGamePaused());
            else p.background(amount);
            if (inventory) {
                int top = InventoryDimming.shade(0xc0101010, shade);
                int bottom = InventoryDimming.shade(0xd0101010, shade);
                p.quad(0, 0, screen.width, screen.height, top, top, bottom, bottom);
            } else if (themed) Glow.room(p, screen.width, screen.height);
            else return false;
            return true;
        } finally { p.end(); }
    }

    public static void title(Minecraft mc, int x, int y) {
        if (!Feature.THEME_GAME.on()) return;
        frame(x, y);
        Surface p = pen(mc);
        try { Glow.room(p, p.guiWidth(), p.guiHeight()); }
        finally { p.end(); }
    }

    public static void start(Minecraft mc, boolean fromTitle) {
        if (!fromTitle && mc.currentScreen instanceof GuiMainMenu && Instant.custom()) transition = System.nanoTime();
    }

    public static void finish(Minecraft mc) {
        if (transition == 0) return;
        float t = (System.nanoTime() - transition) / (Feature.BOOT_FADE.on() ? 5e8f : 2e9f);
        if (t >= 1 || !(mc.currentScreen instanceof GuiMainMenu)) { transition = 0; return; }
        int shade = (Math.round((1 - t) * 255) << 24) | 0x050507;
        Surface p = pen(mc);
        try { p.quad(0, 0, p.guiWidth(), p.guiHeight(), shade, shade, shade, shade); }
        finally { p.end(); }
    }
}
