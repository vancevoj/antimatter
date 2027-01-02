package rip.antimatter.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import rip.antimatter.core.Config;
import rip.antimatter.early.VideoPages;

import java.util.Arrays;

/**
 * Zoom while a key is held. Off until the player chooses a mode in Video Settings; the key itself is in Controls.
 * Normal: four times as close at once. Scroll: the key alone changes nothing, the mouse wheel zooms while it is held. The hands are hidden as long as it is held.
 */
public final class Zoom {
    private static final ZoomLevel LEVEL = new ZoomLevel();
    private static KeyBinding key;
    private static long revision = -1;
    private static String mode = "off";
    private static boolean cinematic, on;

    private Zoom() {
    }

    /** The key goes into Controls and options.txt. */
    public static void add(GameSettings settings) {
        if (settings.keyBindings == null) return;
        if (key == null) key = new KeyBinding("Zoom", Keyboard.KEY_C, "key.categories.misc");
        ZoomKeys.alone(key);
        for (KeyBinding k : settings.keyBindings) if (k == key) return;
        KeyBinding[] all = Arrays.copyOf(settings.keyBindings, settings.keyBindings.length + 1);
        all[all.length - 1] = key;
        settings.keyBindings = all;
        KeyBinding.resetKeyBindingArrayAndHash();
    }

    /** Once in every frame, before the camera is set. */
    public static void frame(Minecraft mc) {
        if (revision != Config.revision()) {
            revision = Config.revision();
            mode = Config.text(VideoPages.ZOOM, "off");
            cinematic = Config.text(VideoPages.ZOOM_CINEMATIC, "true").equals("true");
        }
        boolean wanted = mode.equals("normal") || mode.equals("scroll");
        if (!wanted && !on) return;
        on = wanted && key != null && mc.currentScreen == null && mc.inGameHasFocus && down(key.getKeyCode());
        LEVEL.frame(on, mode.equals("scroll"), System.nanoTime());
    }

    private static boolean down(int code) {
        return code < 0 ? Mouse.isButtonDown(code + 100) : code > 0 && Keyboard.isKeyDown(code);
    }

    /** The field of view of the world in this frame. The hand keeps its own. */
    public static float fov(float game) {
        return on ? (float) LEVEL.fov(game) : game;
    }

    /** How many times as close everything is. */
    public static double level() {
        return on ? LEVEL.level() : 1;
    }

    /** The player's own hands and what is in them are not drawn. */
    public static boolean hidesHands() {
        return on;
    }

    /** The wheel changes the zoom and not the slot in the hotbar. */
    public static boolean wheel(double turned) {
        if (!on || turned == 0 || !mode.equals("scroll")) return false;
        LEVEL.wheel(turned);
        return true;
    }

    /** The camera follows the mouse slowly, as with Minecraft's Cinematic Camera. */
    public static boolean slowCamera() {
        return on && cinematic && LEVEL.level() > 1.001;
    }
}
