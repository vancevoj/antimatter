package rip.antimatter.early;

import rip.antimatter.core.Config;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** Live panels share the time source, controls, font and pixel grid of the startup menu. */
public abstract class PanelScreen extends GuiScreen {
    protected final GuiScreen parent;
    protected final Surface pen = new Surface();
    protected int mx, my;
    protected boolean theme;
    private int focus = -1;
    private String tooltip;
    private long pointed;
    private int last = -1;
    private final Map<String, Glow.State> states = new LinkedHashMap<>();
    private final Map<String, Runnable> actions = new LinkedHashMap<>();
    private String hot;
    private final Map<String, int[]> bounds = new LinkedHashMap<>();

    protected PanelScreen(Object parent) { this.parent = (GuiScreen) parent; }

    /** Names of game classes and fields stay in the client, even with an unremapped add-on. */
    protected final int panelWidth() { return width; }
    protected final int panelHeight() { return height; }
    protected final boolean inWorld() { return mc.theWorld != null; }
    protected final void show(PanelScreen next) { mc.displayGuiScreen(next); }
    protected final void copyText(String value) { setClipboardString(value); }
    protected final boolean shiftHeld() { return isShiftKeyDown(); }

    protected abstract void paint();
    protected void dismiss() { mc.displayGuiScreen(parent); }
    protected void scroll(int steps) {}
    protected String version() { return VersionLine.OWN; }
    protected void drawVersion(String label) {
        float scale = Math.min(.75f, (width / 2f - 80) / Math.max(1, pen.width(label)));
        if (scale > .4f) pen.text(label, 4, height - 4 - 8 * scale, scale, VersionLine.COLOR);
    }
    protected boolean settingsTheme() { return true; }
    protected boolean background() { return true; }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        mx = mouseX;
        my = mouseY;
        theme = settingsTheme() ? !"false".equals(Config.text("theme.settings", "true"))
                : rip.antimatter.core.Feature.THEME_GAME.on();
        if (background() && !theme) drawDefaultBackground();
        hot = tooltip = null;
        actions.clear();
        bounds.clear();
        pen.begin(mc);
        try {
            Glow.frame(mx, my, Mouse.isInsideWindow());
            if (background() && theme) {
                pen.background(rip.antimatter.visual.Effects.blur(false));
                Glow.room(pen, width, height);
            }
            paint();
            String label = version();
            if (label != null) drawVersion(label);
            int id = hot == null ? -1 : hot.hashCode();
            if (id != last) {
                last = id;
                pointed = System.nanoTime();
            }
            if (tooltip != null && System.nanoTime() - pointed > 450_000_000L) {
                int max = Math.min(width - 16, 210);
                java.util.List<String> lines = mc.fontRendererObj.listFormattedStringToWidth(tooltip, max);
                int w = 0;
                for (String s : lines) w = Math.max(w, pen.width(s));
                int x = Math.max(6, Math.min(mx + 10, width - w - 6));
                int y = Math.max(6, Math.min(my + 14, height - lines.size() * 10 - 6));
                Glow.panel(pen, x - 4, y - 4, w + 8, lines.size() * 10 + 7);
                for (String s : lines) { pen.text(s, x, y, 1, 0xfff7f9ff); y += 10; }
            }
        } finally { pen.end(); }
    }

    protected void title(String name) {
        if (theme) Glow.title(pen, name, 0, 0, width, height >= 300 ? 24 : 19, false);
        else center(name, width / 2, 6, 0xffffffff);
    }
    protected void center(String name, int x, int y, int color) {
        pen.text(name, x - pen.width(name) / 2, y, 1, color);
    }
    protected Glow.State state(String name) { return states.computeIfAbsent(name, key -> new Glow.State()); }
    protected boolean area(String name, int x, int y, int w, int h, Runnable action) {
        boolean over = mx >= x && mx < x + w && my >= y && my < y + h;
        if (over) hot = name;
        if (action != null) {
            actions.put(name, action);
            bounds.put(name, new int[]{x, y, x + w, y + h});
        }
        return over || action != null && focus == actions.size() - 1;
    }
    protected void tip(String name, String hint) { if (name.equals(hot)) tooltip = hint; }
    protected void button(String id, int x, int y, int w, String text, Runnable run) {
        boolean over = area(id, x, y, w, 20, run);
        if (theme) Glow.button(pen, state(id), x, y, w, 20, text, run != null, over);
        else plain(x, y, w, text, run != null, over);
    }
    protected void plain(int x, int y, int w, String text, boolean active, boolean over) {
        pen.nativeButton(x, y, w, text, active, over);
    }
    protected void toggle(String id, int x, int y, int w, String text, boolean on, Runnable run) {
        boolean over = area(id, x, y, w, 20, run);
        if (theme) Glow.toggle(pen, state(id), x, y, w, 20, text, null, on, run != null, over, true);
        else plain(x, y, w, text + (on ? ": ON" : ": OFF"), run != null, over);
    }
    protected void choice(String id, int x, int y, int w, String name, String value, int i, int n, Runnable run) {
        boolean over = area(id, x, y, w, 20, run);
        if (theme) Glow.choice(pen, state(id), x, y, w, 20, name, value, null, i, n, run != null, over, true);
        else plain(x, y, w, name + ": " + value, run != null, over);
    }
    @Override protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) dismiss();
        if (actions.isEmpty()) return;
        if (key == Keyboard.KEY_TAB) focus = Math.floorMod(focus + (isShiftKeyDown() ? -1 : 1), actions.size());
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_SPACE) {
            if (focus >= 0 && focus < actions.size()) actions.values().toArray(new Runnable[0])[focus].run();
        }
    }
    @Override protected void mouseClicked(int x, int y, int button) {
        focus = -1;
        if (button != 0 && button != 1) return;
        Runnable action = null;
        for (Map.Entry<String, int[]> entry : bounds.entrySet()) {
            int[] b = entry.getValue();
            if (x >= b[0] && y >= b[1] && x < b[2] && y < b[3] && (button == 0 || reverse(entry.getKey()))) action = actions.get(entry.getKey());
        }
        if (action != null) {
            Instant.click();
            action.run();
        }
    }
    protected boolean reverse(String id) { return false; }
    @Override public void handleMouseInput() {
        try { super.handleMouseInput(); }
        catch (RuntimeException error) { throw error; }
        catch (Exception error) { throw new IllegalStateException(error); }
        int delta = Mouse.getEventDWheel();
        if (delta != 0) scroll(Integer.signum(delta));
    }
    @Override public void onGuiClosed() { pen.delete(); }
}
