package rip.antimatter.frame;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.MouseHelper;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

/** Each relative report is consumed exactly once by the game. Delayed polls keep their counts for the next real input step. */
public final class MouseHooks {
    private static final MouseResampler filter = new MouseResampler();
    private static long revision = -1;
    private static int savedX, savedY;
    private static boolean recentered;
    private static EntityPlayerSP owner;
    private static long sample;

    private MouseHooks() {}

    private static void clear() {
        filter.clear();
        savedX = savedY = 0;
        owner = null;
        sample = 0;
    }

    public static void begin(Minecraft mc) {
        // LWJGL can report a cursor warp as relative motion when a grab returns.
        // Consume just this poll, leaving button and scroll events untouched.
        recentered = WindowReturn.regainedFocus() && mc.inGameHasFocus && mc.currentScreen == null;
        if (recentered) clear();
        if (owner != null && (owner != mc.thePlayer || !mc.inGameHasFocus || mc.currentScreen != null || !Display.isActive())) clear();
    }

    public static void poll(MouseHelper input) {
        input.mouseXYChange();
        if (recentered) { input.deltaX = input.deltaY = 0; recentered = false; }
        sample = System.nanoTime();
        input.deltaX += savedX;
        input.deltaY += savedY;
        savedX = savedY = 0;
    }

    public static void turn(EntityPlayerSP player, float dx, float dy) {
        Minecraft mc = Minecraft.getMinecraft();
        if (player != owner) {
            filter.clear();
            owner = player;
        }
        if (revision != Config.revision()) {
            revision = Config.revision();
            String mode = Config.text("mouse.mode", "auto");
            filter.setMode("always".equals(mode) ? MouseResampler.Mode.ALWAYS : "off".equals(mode)
                    ? MouseResampler.Mode.OFF : MouseResampler.Mode.AUTO);
        }
        if (!Feature.MOUSE_RESAMPLE.on() || mc.gameSettings.smoothCamera || rip.antimatter.client.Zoom.slowCamera()) {
            double[] rest = filter.flush();
            player.setAngles(dx + (float) rest[0] * unit(mc), dy + (float) rest[1] * unit(mc));
            return;
        }
        long now = System.nanoTime();
        long span = FrameTimeline.lastInterval();
        // In counts of the mouse: the view only ever turns by whole ones, as in Minecraft, and servers look at that.
        float unit = unit(mc);
        if (dx != 0 || dy != 0) filter.add(sample > 0 ? sample : now, counts(dx / unit), counts(dy / unit), span > 0 ? span : 16666667L);
        double[] motion = filter.take(now);
        player.setAngles((float) motion[0] * unit, (float) motion[1] * unit);
    }

    /** Poll motion only. Keyboard, wheel and button events stay in LWJGL's queue. */
    public static void late(Minecraft mc) {
        if (mc.thePlayer == null || !mc.inGameHasFocus || mc.currentScreen != null || mc.gameSettings.smoothCamera
                || !Mouse.isCreated() || !Mouse.isGrabbed() || !Display.isActive()) return;
        owner = mc.thePlayer;
        Display.processMessages();
        Mouse.poll();
        savedX += Mouse.getDX();
        savedY += Mouse.getDY();
    }

    /** What the game makes of one count of the mouse. */
    private static float unit(Minecraft mc) {
        float f = mc.gameSettings.mouseSensitivity * .6F + .2F;
        return f * f * f * 8;
    }

    private static double counts(double v) {
        double whole = Math.rint(v);
        return Math.abs(v - whole) < .01 ? whole : v;
    }

    private static float step(Minecraft mc) {
        return unit(mc) * .15F;
    }

    public static float yaw(Minecraft mc) { return savedX * step(mc); }
    public static float pitch(Minecraft mc) { return savedY * step(mc) * (mc.gameSettings.invertMouse ? 1 : -1); }
}
