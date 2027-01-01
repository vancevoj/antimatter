package rip.antimatter.boot;

import net.minecraft.client.gui.GuiGraphics;

/**
 * The still-loading bar of the screens that wait for loading (Finishing loading, the join line): on the first load
 * weighted by how long each phase took on the last launch, otherwise it follows the background tasks. The menus have
 * no bar along their bottom edge any more.
 */
public final class LoadBar {
    private static float shown;

    private LoadBar() {
    }

    static void reset() {
        shown = 0f;
    }

    /**
     * A loading bar band at half the thickness it had, never under one physical
     * pixel. {@code oldPx} is the old thickness in GUI pixels from {@code y0}; {@code bottom} keeps the band on the
     * lower edge of that space (the screen-bottom bar), otherwise it is centred in it.
     */
    static void band(GuiGraphics g, int x0, int x1, int y0, int oldPx, boolean bottom, int color) {
        if (x1 <= x0) {
            return;
        }
        double scale = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
        double physical = Math.max(1, Math.round(oldPx * scale / 2.0));
        float h = (float) (physical / scale);
        float top = bottom ? y0 + oldPx - h : y0 + (oldPx - h) / 2f;
        g.pose().pushPose();
        g.pose().translate(0, top, 0);
        g.pose().scale(1f, h, 1f);
        g.fill(x0, 0, x1, 1, rip.antimatter.early.Tint.light(color));
        g.pose().popPose();
    }

    public static void drawCentered(GuiGraphics g, int cx, int y, int w) {
        float t = InstantHome.bar();
        float p = Math.max(shown, t >= 0 ? t : Deferred.progress());
        band(g, cx - w / 2, cx + w / 2, y, 2, false, 0x40FFFFFF);
        band(g, cx - w / 2, cx - w / 2 + Math.round(w * Math.min(1f, p)), y, 2, false, 0xFFFFFFFF);
    }
}
