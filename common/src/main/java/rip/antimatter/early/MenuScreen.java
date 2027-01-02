package rip.antimatter.early;

import rip.antimatter.gui.VideoSettings;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** Live input bridge. Early navigation keeps the open tab, search, group expansion and scroll position. */
public class MenuScreen extends GuiScreen {
    protected final GuiScreen parent;
    final Nav nav;

    protected MenuScreen(GuiScreen parent, Nav early) {
        this.parent = parent;
        this.nav = early == null ? Nav.video(Instant.gameDir()) : early;
        this.nav.vt.live = true;
        this.nav.detachVideo();
    }

    public static MenuScreen skin(GuiScreen parent) {
        Nav nav = new Nav(new VanillaTitle(), Instant.gameDir());
        nav.push(Nav.sub(nav, "skin"));
        return new MenuScreen(parent, nav);
    }

    @Override public void initGui() {
        GameOptions.synchronize(nav);
        nav.size(mc.displayWidth, mc.displayHeight);
        Keyboard.enableRepeatEvents(true);
    }

    @Override public void drawScreen(int x, int y, float partial) {
        nav.render(0, mc.displayWidth, mc.displayHeight, width, height, x, y, 0, 1);
        follow();
    }

    @Override protected void keyTyped(char c, int key) {
        nav.key(Instant.code(key), 0);
        if (c >= 32 && c != 127) nav.chr(c);
        follow();
    }

    @Override protected void mouseClicked(int x, int y, int button) {
        nav.cursor(x, y, width, height);
        nav.button(button, true);
        follow();
    }

    @Override protected void mouseReleased(int x, int y, int button) {
        nav.cursor(x, y, width, height);
        nav.button(button, false);
        follow();
        GameOptions.flush();
    }

    @Override protected void mouseClickMove(int x, int y, int button, long time) {
        nav.cursor(x, y, width, height);
        follow();
    }

    @Override public void handleMouseInput() {
        try { super.handleMouseInput(); }
        catch (Exception error) { throw new IllegalStateException(error); }
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) nav.scroll(Math.signum(wheel));
    }

    private void follow() {
        GameOptions.apply(nav, false);
        if (!nav.active()) {
            mc.displayGuiScreen(parent);
        } else if (nav.queuedAction != null) {
            String key = nav.queuedClick;
            nav.back();
            nav.unqueue();
            MenuRoutes.open(mc, this, key);
        } else if (GameOptions.resize()) {
            ScaledResolution size = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
            setWorldAndResolution(mc, size.getScaledWidth(), size.getScaledHeight());
        }
    }

    @Override public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        nav.delete();
        GameOptions.flush();
    }
}
