package rip.antimatter.start;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import rip.antimatter.boot.BootClock;
import rip.antimatter.boot.InstantNavHandOver;
import rip.antimatter.core.Log;
import rip.antimatter.early.Menus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonInfo;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** The game's side of {@link Start}: what happens between the first frame of the game and its own title screen. */
public final class StartHand {
    /** Lines the edition's title shows, for the next start (a mod loader adds its own): name in StartMemory, lines. Null: Minecraft's one line. */
    public static Supplier<Map<String, List<String>>> lines;

    private StartHand() {
    }

    /** At the head of a frame. True: the frame was ours, the game draws none. */
    public static boolean frame(Minecraft mc) {
        InstantNavHandOver.tick(mc);
        click(mc);
        if (!Start.on()) {
            if (!told) tell();
            TitleShots.frame(mc);
            return false;
        }
        if (!Start.taken()) {   // another mod made a window of its own instead: ours is one too many
            Start.drop();
            return false;
        }
        if (mc.getWindow().shouldClose() || Start.leaving()) {   // closed while it still loads: gone at once, the rest ends behind it
            closeCleanly();
            if (Start.away()) exit();
            mc.stop();   // next to other mods the game ends in its own way, they may have something to save
            return true;
        }
        full(mc);
        if (mc.gui.overlay() instanceof LoadingOverlay o) {
            if (o.fadeOutStart == -1 && o.reload.isDone()) o.tick();   // now, not with the next tick
            if (mc.gui.overlay() == o && o.fadeOutStart != -1) mc.gui.setOverlay(null);
            Start.progress = o.reload.getActualProgress();
            if (mc.gui.overlay() instanceof LoadingOverlay) return Start.loading();
        }
        Start.Handed h = Start.handOver();
        if (h != null) take(mc, h);
        return false;
    }

    /**
     * Nothing was played, nothing is open: the program ends without taking the game apart. That would destroy the graphics device
     * while other cores still build pipelines on it.
     */
    private static void exit() {
        Thread.ofPlatform().daemon().name("Antimatter exit").start(() -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException ignored) {
                // then at once
            }
            Runtime.getRuntime().halt(0);
        });
        System.exit(0);
    }

    private static boolean asked;
    private static long askedAt;
    private static int tries;

    /** Full screen or not at once, and not with the game's first own frame: its key and option work already. */
    private static void full(Minecraft mc) {
        Boolean exclusive = Menus.wish("exclusiveFullscreen"), on = Menus.wish("fullscreen");
        if (exclusive != null) mc.options.exclusiveFullscreen().set(exclusive);
        if (on != null) choose(mc, on);
        Window w = mc.getWindow();
        if (w.fullscreenRequested != w.fullscreen) {
            long t = System.nanoTime();
            if (w.fullscreenRequested != asked) tries = 0;
            // A window system that takes its time, or refuses, is not asked in every frame: each time waits for it.
            if (tries == 0 || tries < 4 && t - askedAt > 300_000_000L) {
                asked = w.fullscreenRequested;
                askedAt = t;
                tries++;
                w.updateFullscreenIfChanged();
            }
        } else tries = 0;
        Start.follow(w.fullscreenRequested);
    }

    private static void choose(Minecraft mc, boolean on) {
        if (mc.options.fullscreen().get() == on) return;
        mc.options.fullscreen().set(on);
        mc.options.save();
    }

    /** Between two steps of the game's own preparation: the picture goes on. */
    public static void pump() {
        Minecraft mc = Minecraft.getInstance();
        if (Start.gameFull == null && mc != null && mc.options != null) Start.gameFull = on -> choose(mc, on);
        Start.pump();
    }

    private static void take(Minecraft mc, Start.Handed h) {
        BootClock.mark("title");
        mc.gameRenderer.panorama().spin = h.spin();
        GpuSurface.Configuration c = mc.windowSurface().currentConfiguration().orElse(null);
        if (c != null && c.equals(h.config()) && !mc.windowSurface().isSuboptimal()) {   // nothing to set up anew
            mc.windowSurfaceNeedsReconfiguring = false;
            mc.surfaceIsInvalid = false;
        }
        Screen s = mc.gui.screen();
        if (s instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen welcome && h.menu() != null) {
            if ("false".equals(h.menu().options().get("onboardAccessibility"))) {
                welcome.onClose();
                s = mc.gui.screen();
            } else {
                InstantNavHandOver.start(mc, welcome, h.menu());
            }
        }
        if (s instanceof TitleScreen t) {
            t.fading = false;
            t.fadeWidgets(1);
            if (h.menu() != null) InstantNavHandOver.start(mc, s, h.menu());
            if (h.pressed() != null && mc.gui.screen() == s) {
                MouseButtonInfo left = new MouseButtonInfo(1, 0);
                if (!h.pressed().startsWith("@") && s.getChildAt(h.x(), h.y()).orElse(null) instanceof AbstractButton b && b.active) b.onPress(left);   // it was heard when it was pressed
                else {
                    on = s;
                    click = h;
                    wait = 4;
                }
            }
        }
        if (lines != null) lines.get().forEach(h.memory()::lines);
        h.memory().done(true);
        tell();
    }

    private static Screen on;
    private static Start.Handed click;
    private static int wait;

    /** A click on something another mod has put there: it knows its place only once it was drawn, and may listen wherever the game reads the mouse. So it goes the way of every click. */
    private static void click(Minecraft mc) {
        if (click == null || mc.gui.screen() == on && --wait > 0) return;
        Start.Handed h = click;
        Screen s = on;
        click = null;
        on = null;
        if (mc.gui.screen() != s) return;
        Window w = mc.getWindow();
        double x = mc.mouseHandler.xpos, y = mc.mouseHandler.ypos;
        MouseButtonInfo left = new MouseButtonInfo(1, 0);
        try {
            mc.mouseHandler.xpos = h.x() / MouseHandler.getScaledXPos(w, 1);
            mc.mouseHandler.ypos = h.y() / MouseHandler.getScaledYPos(w, 1);
            mc.mouseHandler.onButton(w.handle(), left, 1);
            mc.mouseHandler.onButton(w.handle(), left, 0);
        } finally {
            mc.mouseHandler.xpos = x;
            mc.mouseHandler.ypos = y;
        }
    }

    private static boolean told;

    /** What the start did, or why there was no early window, goes to the game's log once. */
    private static void tell() {
        told = true;
        for (String l : Start.story()) Log.info("Start: " + l);
    }

    /** Before the game's frame goes to the window. */
    public static void fade(Minecraft mc, GpuTextureView picture) {
        if (Start.on()) Start.fade(picture, mc.gameRenderer.panorama().spin, picture.getWidth(0), picture.getHeight(0));
    }

    // Mouse and keys while the game still loads: it has no screen to give them to. True: they were for a menu of ours.

    private static boolean loads(Minecraft mc) {
        return Start.on() && mc.gui.overlay() instanceof LoadingOverlay;
    }

    public static void button(Minecraft mc, int button, boolean down, double x, double y) {
        if (!loads(mc)) return;
        if (mc.options.keyFullscreen.matches(InputConstants.Type.MOUSE.getOrCreate(button))) {   // the game asks for it only once the title is there
            if (down) choose(mc, !mc.options.fullscreen().get());
        } else Start.loadingButton(button, down, x, y);
    }

    public static void wheel(Minecraft mc, double lines) {
        if (loads(mc)) Start.loadingWheel(lines);
    }

    public static boolean key(Minecraft mc, int place, boolean down) {
        return loads(mc) && Start.loadingKey(place, down);
    }

    public static boolean text(Minecraft mc, String text) {
        return loads(mc) && Start.loadingText(text);
    }

    /** The game's window object for the window that is open already. False: it is another one. */
    public static boolean adopt(Window w) {
        Map<String, Object> m = Start.geometry(w.handle());
        if (m == null) return false;
        w.x = (Integer) m.get("x");
        w.y = (Integer) m.get("y");
        w.width = (Integer) m.get("width");
        w.height = (Integer) m.get("height");
        w.windowedX = (Integer) m.get("windowedX");
        w.windowedY = (Integer) m.get("windowedY");
        w.windowedWidth = (Integer) m.get("windowedWidth");
        w.windowedHeight = (Integer) m.get("windowedHeight");
        w.fullscreen = (Boolean) m.get("fullscreen");
        w.fullscreenRequested = (Boolean) m.get("fullscreenRequested");
        w.borderlessFullscreen = (Boolean) m.get("borderlessFullscreen");
        w.exclusiveFullscreen = (Boolean) m.get("exclusiveFullscreen");
        Start.window(w);
        choose(Minecraft.getInstance(), w.fullscreenRequested);   // switched after the game had read its options
        Start.minimized = w::isIconified;
        adopted = w;
        return true;
    }

    private static Window adopted;

    public static boolean adopted(Window w) {
        return w == adopted;
    }

    /** The player closed the window while the game was still loading: the next start must not take that for a crash. */
    static void closeCleanly() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) return;
        mc.options.startedCleanly = true;
        mc.options.save();
    }
}
