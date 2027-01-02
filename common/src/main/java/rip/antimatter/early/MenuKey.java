package rip.antimatter.early;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

/** The early menu opens before the game reads its keyboard queue. Match only that first key down.
 * A second key or a release still goes through the game and any other input handlers unchanged. */
public final class MenuKey {
    private static int pending, held;
    private static GuiScreen target;

    private MenuKey() {}

    public static boolean pressed(int code) { return code != held && Keyboard.isKeyDown(code); }

    public static void poll() {
        if (held != 0 && !Keyboard.isKeyDown(held)) held = 0;
        if (target != null && (target != Minecraft.getMinecraft().currentScreen || Keyboard.getNumKeyboardEvents() == 0)) clear();
    }

    public static boolean waiting() { return target != null; }

    public static void opened(GuiScreen screen, int code) {
        target = screen;
        held = pending = code;
    }

    public static boolean consume(Object screen) {
        if (target == null) return false;
        boolean match = target == screen && pending == Keyboard.getEventKey() && Keyboard.getEventKeyState();
        clear();
        return match;
    }

    private static void clear() {
        target = null;
        pending = 0;
    }
}
