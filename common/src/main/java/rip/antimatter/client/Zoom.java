package rip.antimatter.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import rip.antimatter.core.Config;

import java.util.List;

/**
 * Zoom while a key is held. Off until the player chooses a mode in Video Settings; the key itself is in Controls.
 * Normal: four times as close at once. Scroll: the key alone changes nothing, the mouse wheel zooms while it is held. The hands are hidden as long as it is held.
 */
public final class Zoom {
    public static final String MODE = "zoom.mode", CINEMATIC = "zoom.cinematic";
    public static final List<String> MODES = List.of("off", "normal", "scroll");

    private static final ZoomLevel LEVEL = new ZoomLevel();
    private static volatile boolean held;
    private static boolean on;
    private static double smaller = 1;

    private Zoom() {
    }

    public static boolean off() {
        return Config.zoomMode.equals("off");
    }

    /** A key or mouse button goes down or up. */
    public static void key(InputConstants.Key key, boolean down) {
        if (ZoomKey.is(key)) held = down;
    }

    /** A screen opens or the window loses the focus: no key counts as held. */
    public static void released() {
        held = false;
    }

    /** Once in every frame, before the camera is set. */
    public static void frame() {
        if (!held && !on) return;
        on = held && !off() && ClientScreens.none(Minecraft.getInstance());
        LEVEL.frame(on, Config.zoomMode.equals("scroll"), System.nanoTime());
    }

    /** The field of view of the world in this frame. The hand keeps its own. */
    public static double fov(double game) {
        if (!on) return game;
        double near = LEVEL.fov(game);
        smaller = Math.tan(Math.toRadians(near) / 2) / Math.tan(Math.toRadians(game) / 2);
        return near;
    }

    /** By this a block is smaller without the zoom. Distant Land keeps its detail with it: it would build all of itself again each time the key goes down. */
    public static double smaller() {
        return on ? smaller : 1;
    }

    /** The player's own hands and what is in them are not drawn. */
    public static boolean hidesHands() {
        return on;
    }

    /** The wheel changes the zoom and not the slot in the hotbar. */
    public static boolean wheel(double turned) {
        if (!on || turned == 0 || !Config.zoomMode.equals("scroll")) return false;
        LEVEL.wheel(turned);
        return true;
    }

    /** The camera follows the mouse slowly, as with Minecraft's Cinematic Camera. */
    public static boolean slowCamera() {
        return on && Config.zoomCinematic && LEVEL.level() > 1.001;
    }
}
