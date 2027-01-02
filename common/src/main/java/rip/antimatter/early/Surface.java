package rip.antimatter.early;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;

/** GUI coordinates for overlays and standalone panels, with their own pixel-aligned scale. */
public final class Surface implements Glow.Canvas {
    private final NavGui gui;
    private int factor, w, h;
    private float x, y, zoom = 1;

    public Surface() {
        VanillaTitle vt = new VanillaTitle();
        vt.live = true;
        gui = NavGui.create(vt);
    }

    public void begin(Minecraft mc) {
        ScaledResolution screen = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        factor = screen.getScaleFactor();
        w = screen.getScaledWidth();
        h = screen.getScaledHeight();
        place(0, 0, 1);
        gui.begin(0, mc.displayWidth, mc.displayHeight, factor, true);
    }

    void nativeButton(int x, int y, int width, String caption, boolean active, boolean hover) {
        gui.sprite(!active ? "widget/button_disabled" : hover ? "widget/button_highlighted" : "widget/button", x, y, width, 20);
        gui.scrollingText(caption, x + 2, y, x + width - 2, y + 20, !active ? 0xffa0a0a0 : hover ? 0xffffff80 : 0xffe0e0e0);
    }
    public void background(int blur) { gui.background(-Instant.spin(), blur); }
    public void blur(int amount, boolean paused) { gui.blur(amount * factor, paused); }
    public void end() { gui.end(); }
    public void delete() { gui.delete(); }
    public void place(float left, float top, float scale) { x = left; y = top; zoom = scale; }
    public int factor() { return factor; }
    public int guiWidth() { return w; }
    public int guiHeight() { return h; }
    public int width(String text) { return gui.light.width(text); }
    public float pixel() { return 1f / (factor * zoom); }
    public void quad(float l, float t, float r, float b, int tl, int tr, int bl, int br) {
        gui.light.quad(x + l * zoom, y + t * zoom, x + r * zoom, y + b * zoom, tl, tr, bl, br);
    }
    public void text(String s, float left, float top, float scale, int color) {
        gui.light.text(s, x + left * zoom, y + top * zoom, scale * zoom, color);
    }

    public void clip(float l, float t, float r, float b) {
        gui.scissorPixels(Math.round((x + zoom * l) * factor), Math.round((y + zoom * t) * factor),
                Math.round((x + zoom * r) * factor), Math.round((y + zoom * b) * factor));
    }
    public void unclip() { gui.noScissor(); }
}
