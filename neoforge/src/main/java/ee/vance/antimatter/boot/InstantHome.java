package ee.vance.antimatter.boot;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.GlCapture;
import ee.vance.antimatter.early.Instant;
import ee.vance.antimatter.early.Poses;
import ee.vance.antimatter.early.Replayer;
import ee.vance.antimatter.early.Scene;
import ee.vance.antimatter.early.Timeline;
import ee.vance.antimatter.mixin.instant.PanoramaRendererAccess;
import ee.vance.antimatter.mixin.instant.ScreenPanoramaAccess;
import ee.vance.antimatter.mixin.instant.SplashManagerAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.SplashRenderer;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.loading.NeoForgeLoadingOverlay;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static org.lwjgl.opengl.GL32C.*;

/**
 * Game side of the instant home screen ({@code boot.instantHome}).
 *
 * <ol>
 * <li>While the first resource load runs, the loading screen is replaced by the recorded home screen (the early window
 * showed it from its first frames). When the load is done the loading screen closes at once: the real title screen
 * continues the panorama at the same angle and shows the same splash line.</li>
 * <li>Its first frame is compared pixel for pixel with a replay of the recording at the same angle, splash clock and
 * hovered button. A difference drops the recording (next launch: FML's normal window) and records a new one.</li>
 * <li>A click made before the game was ready runs on the real button now.</li>
 * <li>Recording, when needed: offscreen, the title screen is drawn once plainly, once per button hovered and once with
 * the mouse elsewhere; a second plain pass a second later proves it does not animate. The replay of the plain pass must
 * give the same pixels in this GL context before the recording is kept.</li>
 * </ol>
 */
public final class InstantHome {
    /** Non-null only during a recording pass. Read by the GlStateManager hook on every draw. */
    public static volatile GlCapture capture;

    private static final boolean PRESENT = earlyPresent();

    /**
     * True while the title extras are recorded: item icons take vanilla's path, whose draws are in GUI units and so can
     * be placed at any GUI scale (the icon atlas copies pixels made at one scale).
     */
    public static volatile boolean vanillaItems;

    // What the real render used last (proof and recording).
    private static float lastYaw = Float.NaN;
    private static float lastPitch = 10f;
    private static long lastMillis = -1;
    private static boolean splashSeen;
    private static final float[] splashBase = new float[16];
    private static int splashW, splashColor;
    private static String splashText;

    private static boolean pinning;
    private static float pinYaw = Float.NaN;
    private static long pinMillis = -1;

    private static boolean overlayHandled;
    private static boolean splashTaken;
    private static boolean proofPending;
    private static String forcedSplash;
    private static boolean recordNeeded = true;
    private static int titleFrames;
    private static long titleOpened;
    private static Screen titleScreen;
    /** The screen must have been open this long before it is recorded, and look the same this much later. */
    private static final long SETTLE_NANOS = 3_000_000_000L;
    private static final long STATIC_NANOS = 2_000_000_000L;
    private static int attempts;
    private static Recording rec;
    private static String lastResult = "";

    private InstantHome() {
    }

    private static boolean earlyPresent() {
        try {
            Class.forName("ee.vance.antimatter.early.Instant", false, InstantHome.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean on() {
        return PRESENT && Feature.BOOT_INSTANT.on();
    }

    // ---------------------------------------------------------------- timeline and bar

    /** Boot probe marks feed the bar's timeline (works even when the probe itself is off). */
    private static final java.util.concurrent.atomic.AtomicBoolean END_SEEN = new java.util.concurrent.atomic.AtomicBoolean();

    public static void mark(String name, double t) {
        if (!PRESENT) {
            return;
        }
        Instant.mark(name, t);
        // Two places mark the end (the deferred load and the first title frame) and every later deferred reload marks it
        // again: the timeline is saved and the report logged for the first only.
        if (Timeline.END.equals(name) && END_SEEN.compareAndSet(false, true)) {
            Timeline.save();
            // The same lines as /antimatter boot, once, for logs from launches nobody typed the command in.
            Minecraft.getInstance().execute(() -> report().forEach(l -> Log.info(l)));
        }
    }

    /** The bar's value for the first load (weighted by last launch's timeline), or -1 when unknown or not the first load. */
    public static float bar() {
        if (!PRESENT || Instant.loadingDone()) {
            return -1;
        }
        return Instant.bar();
    }

    // ---------------------------------------------------------------- hooks from mixins

    public static void panoramaStart(float pitch, float yaw, float alpha) {
        lastPitch = pitch;
        lastYaw = pinYaw(yaw);
        GlCapture c = capture;
        if (c != null) {
            c.tag(Scene.TAG_PANORAMA);
        }
    }

    public static void panoramaEnd() {
        GlCapture c = capture;
        if (c != null) {
            c.tag(Scene.TAG_NONE);
        }
    }

    public static void splashStart(Matrix4f pose, int screenWidth, int fontWidth, int color, String text) {
        pose.get(splashBase);
        splashW = screenWidth;
        splashColor = color;
        splashText = text;
        splashSeen = true;
        GlCapture c = capture;
        if (c != null) {
            c.tag(Scene.TAG_SPLASH);
        }
    }

    public static void splashEnd() {
        GlCapture c = capture;
        if (c != null) {
            c.tag(Scene.TAG_NONE);
        }
    }

    /** During recording passes the splash clock is pinned (offscreen only), so passes compare pixel for pixel. */
    public static long splashMillis(long millis) {
        if (pinning) {
            if (pinMillis < 0) {
                pinMillis = millis;
            }
            millis = pinMillis;
        }
        lastMillis = millis;
        return millis;
    }

    /** NeoForge's update mark: which look recording passes pin (0 or 1), and the clock the last real frame used. */
    private static boolean blinkAlt;
    private static volatile long lastBlinkMillis;

    /** The Mods button's blink clock: pinned to one look in recording passes, else the game's own (noted for the proof). */
    public static long blinkMillis(long millis) {
        if (pinning) {
            millis = blinkAlt ? 800L : 0L;
        }
        lastBlinkMillis = millis;
        return millis;
    }

    /** Title extras passes: the blink clock pinned to one look (on), or the game's own again (off). */
    static void pinBlink(boolean on, boolean alt) {
        pinning = on;
        blinkAlt = alt;
    }

    public static void blinkStart(GuiGraphics g) {
        GlCapture c = capture;
        if (c != null) {
            g.flush();
            c.blinkPhase = blinkAlt ? 1 : 0;
            c.tag(Scene.TAG_BLINK);
        }
    }

    public static void blinkEnd(GuiGraphics g) {
        GlCapture c = capture;
        if (c != null) {
            g.flush();
            c.tag(Scene.TAG_NONE);
        }
    }

    public static float pinYaw(float yaw) {
        if (!pinning) {
            return yaw;
        }
        if (Float.isNaN(pinYaw)) {
            pinYaw = yaw;
        }
        return pinYaw;
    }

    /** Title buttons and what they open, noted at the end of TitleScreen.init (before menu mods change their text). */
    static final java.util.Map<net.minecraft.client.gui.components.AbstractWidget, String> BUTTON_ACTIONS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public static void noteTitleButtons(Screen screen) {
        TitleExtras.noteOwn(screen);
        try {
            for (net.minecraft.client.gui.components.events.GuiEventListener l : screen.children()) {
                if (l instanceof net.minecraft.client.gui.components.AbstractWidget aw
                        && aw.getMessage().getContents() instanceof TranslatableContents tc) {
                    String a = switch (tc.getKey()) {
                        case "menu.singleplayer" -> "singleplayer";
                        case "menu.multiplayer" -> "multiplayer";
                        case "menu.options" -> "options";
                        case "options.language", "narrator.button.language" -> "language";
                        case "options.accessibility", "narrator.button.accessibility" -> "accessibility";
                        case "menu.quit" -> "quit";
                        default -> null;
                    };
                    if (a != null) {
                        BUTTON_ACTIONS.put(aw, a);
                    }
                }
            }
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_INSTANT, t);
        }
    }

    /** A mouse press while the home screen is up belongs to it. */
    public static boolean press(long window, int button, int action) {
        try {
            return on() && Instant.onButton(window, button, action);
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_INSTANT, t);
            return false;
        }
    }

    // ---------------------------------------------------------------- click sound

    /** True while a click made early runs on the real button (it already sounded on the early screen). */
    private static boolean replayingClick;

    public static boolean clickAlreadySounded() {
        return replayingClick;
    }

    /** The game starts its sound engine: the early click's own audio closes first. */
    public static void realSoundStarting() {
        if (PRESENT) {
            Instant.realSoundStarting();
        }
    }

    /** The game's sound engine is up: the early screens' clicks are played by the game from now on. */
    public static void realSoundStarted() {
        if (PRESENT) {
            // Only a static call here: GameClick (and the vanilla sound classes it names) loads at the first such click.
            Instant.gameClick = () -> GameClick.play();
        }
    }

    /**
     * Before the game picks its first screens: the accessibility onboarding the player finished on the early screen is
     * marked finished through the real Options and saved, as the game does when that screen closes, so it does not show
     * it again. Not finished early: the game shows its own as usual.
     */
    public static void beforeInitialScreens(Minecraft mc) {
        try {
            if (on() && Instant.onboardingFinishedEarly() && mc.options.onboardAccessibility) {
                mc.options.onboardingAccessibilityFinished();
                Log.info("Instant home: accessibility onboarding finished on the early screen, the game skips its own");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_INSTANT, t);
        }
    }

    /**
     * The game's window is being made: fullscreen or not like the early window (no step in between), null when that one
     * has nothing to say. From here on the game's window does the switching the player asks for on the early screens.
     */
    public static Boolean earlyFullscreen(long window) {
        try {
            Boolean full = PRESENT ? Instant.stateForGame(window) : null;
            if (PRESENT && Instant.windowHandle() == window) {
                Instant.gameWindow = new EarlySwitch();
            }
            if (full == null) {
                return null;
            }
            if (Instant.fullscreenChosen()) {
                Minecraft.getInstance().options.fullscreen().set(full); // the file may have been read before the key was pressed
            }
            Log.info("Instant home: window geometry: the game's window starts " + (full ? "fullscreen" : "windowed") + " like the early window (no step in between)");
            return full;
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_INSTANT, t);
            return null;
        }
    }

    /** Between two steps of the game's constructor: the early screens go on. */
    public static void pump() {
        if (!PRESENT || !on()) {
            return;
        }
        try {
            Instant.pump();
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_INSTANT, t);
        }
    }

    /** Fullscreen or not while the early screens are up, through the game's own window and option. */
    private static final class EarlySwitch implements ee.vance.antimatter.early.InstantWindow.GameWindow {
        @Override
        public boolean full(Boolean wish, boolean now) {
            Minecraft mc = Minecraft.getInstance();
            Window w = mc.getWindow();
            if (w == null) {
                return false; // still being made
            }
            if (wish != null) {
                if (w.isFullscreen() != wish) {
                    w.toggleFullScreen();
                }
                mc.options.fullscreen().set(w.isFullscreen());
            }
            if (now) {
                ((WindowSwitch) (Object) w).antimatter$switchNow();
            }
            return true;
        }

        @Override
        public boolean full() {
            Window w = Minecraft.getInstance().getWindow();
            return w != null ? w.isFullscreen() : Boolean.TRUE.equals(Instant.stateForGame(Instant.windowHandle()));
        }
    }

    /** The game's window does what its next frame would do, for the time in which it draws none. */
    public interface WindowSwitch {
        void antimatter$switchNow();
    }

    public static boolean titleWithoutFade() {
        return on() && Instant.showing();
    }

    public static String takeSplash() {
        String s = forcedSplash;
        forcedSplash = null;
        return s;
    }

    // ---------------------------------------------------------------- loading screen

    /**
     * The startup loading screen still runs every frame exactly as without Antimatter (mods hook its completion, for
     * example FancyMenu applies its layouts there); the recorded home screen is drawn over it. When the loading screen
     * removes itself, the real title screen takes over from the next frames (see {@link #proveAndClick}).
     */
    public static void renderOverlay(Overlay overlay, GuiGraphics g, Runnable original) {
        if (!on() || overlayHandled || !(overlay instanceof LoadingOverlay) || !Instant.showing()) {
            original.run();
            if (on() && overlay instanceof LoadingOverlay) {
                FancyCheck.afterOverlay(g);
            }
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        try {
            if (!splashTaken) {
                splashTaken = true;
                forcedSplash = Instant.splashText();
            }
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_INSTANT, t);
        }
        original.run();
        FancyCheck.afterOverlay(g); // before the early render covers the real loading screen
        try {
            g.flush();
            boolean done = mc.getOverlay() != overlay;
            if (!Instant.renderInGame(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING))) {
                overlayHandled = true;
                Instant.release();
                return;
            }
            if (quitClicked(mc)) {
                overlayHandled = true;
                return;
            }
            if (!done) {
                return;
            }
            overlayHandled = true;
            // The game's mouse handler only learns the cursor position from movement; the home screen already used the
            // real one (hover), so the title screen starts from it too.
            double[] cx = new double[1], cy = new double[1];
            GLFW.glfwGetCursorPos(mc.getWindow().getWindow(), cx, cy);
            ((ee.vance.antimatter.mixin.instant.MouseHandlerAccess) mc.mouseHandler).antimatter$setX(cx[0]);
            ((ee.vance.antimatter.mixin.instant.MouseHandlerAccess) mc.mouseHandler).antimatter$setY(cy[0]);
            // The real panorama goes on from the angle the home screen reached.
            ((PanoramaRendererAccess) ScreenPanoramaAccess.antimatter$panorama()).antimatter$setSpin(Instant.spin());
            // NeoForge's loading screen closed FML's window renderer itself; a vanilla one (some packs) did not.
            Instant.handedOver(!(overlay instanceof NeoForgeLoadingOverlay));
            Instant.noteModCount(net.neoforged.fml.ModList.get().size());
            proofPending = mc.screen instanceof TitleScreen;
            coverStart = System.nanoTime();
            coverFrames = 0;
            Instant.setCovering(proofPending);
            if (!proofPending) {
                // Another first screen (the game's accessibility onboarding): no picture to prove, but what the player
                // did in the early menus (a screen opened from the onboarding, options changed) still carries over.
                if (mc.screen != null) {
                    finishHandOver(mc.screen, Instant.scene());
                } else {
                    Instant.release();
                }
            }
        } catch (Throwable t) {
            overlayHandled = true;
            Instant.release();
            Guard.fail(Feature.BOOT_INSTANT, t);
        }
    }

    // ---------------------------------------------------------------- screen frames

    public static void aroundScreen(Runnable real, Screen screen, GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (!on()) {
            real.run();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        try {
            beforeScreen(mc, screen, partial);
        } catch (Throwable t) {
            abort("recording failed: " + t);
            Log.error("Instant home recording failed", t);
        }
        lastYaw = Float.NaN;
        lastMillis = -1;
        lastBlinkMillis = System.currentTimeMillis();
        FancyCheck.beforeScreen(screen);
        real.run();
        InstantNavHandOver.tick(mc);
        if (titleCover) {
            try {
                coverTitle(mc, screen, g);
            } catch (Throwable t) {
                titleCover = false;
                Instant.release();
                Guard.fail(Feature.BOOT_INSTANT, t);
            }
        }
        FancyCheck.afterScreen(screen, g, mouseX, mouseY, Float.isNaN(lastYaw) ? 0f : lastYaw, lastMillis);
        try {
            if (proofPending) {
                proveAndClick(mc, screen, g, mouseX, mouseY);
            }
        } catch (Throwable t) {
            proofPending = false;
            Instant.setCovering(false);
            Instant.release();
            Guard.fail(Feature.BOOT_INSTANT, t);
        }
    }

    /**
     * The hand-over. A title screen can settle over its first moments (layouts that fade or delay their elements), so
     * the recording shows the settled screen and stays on top of the real one until a real frame is identical to the
     * replay at the same inputs; that frame is the hand-over. A screen that does not get there in time drops the
     * recording.
     */

    private static void proveAndClick(Minecraft mc, Screen screen, GuiGraphics g, int mouseX, int mouseY) {
        if (quitClicked(mc)) { // the early picture still lies over the real title, and takes the clicks
            return;
        }
        Scene s = Instant.scene();
        g.flush();
        if (Deferred.pending() && !Instant.navActive() && !Instant.clickWaiting()) {
            // The real title is up but models and mods' resources still load behind it: it would draw item icons (Create's
            // goggles button) blank until then. The early title stays on top, exactly as it looked, until that is done;
            // a click or an early menu hands over at once.
            if (Instant.renderInGame(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING))) {
                coverStart = System.nanoTime();
                return;
            }
        }
        if (Instant.navActive()) {
            // The player is in an early menu, not on the title: the real screens take over now, no picture to prove. This
            // frame still shows the early menu (the real title under it would flash for a frame); the real screens open
            // before the next one.
            Instant.renderInGame(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING));
            lastResult = "early menu handed over to the real screens";
            Log.info("Instant home: " + lastResult);
            finishHandOver(screen, s);
            return;
        }
        int fb = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        if (s != null && s.synthetic) {
            // The vanilla-style first screen is not a recording: the real title takes over in this frame (same panorama
            // angle, splash line, cursor and, on a vanilla title, the same layout), no waiting for identical pixels. How
            // close it was is measured once: the early title replayed with this frame's inputs against the real frame.
            String close = "";
            if (s.fbW == mc.getWindow().getWidth() && s.fbH == mc.getWindow().getHeight()) {
                int[] r = Instant.proof(fb, hoveredWidget(s, mouseX, mouseY), Float.isNaN(lastYaw) ? 0f : lastYaw, lastMillis, lastBlinkMillis);
                if (r != null) {
                    close = r[0] == 0 ? ", identical to the early title at the same moment"
                            : String.format(Locale.ROOT, ", %d pixels differ from the early title at the same moment (%d,%d to %d,%d)", r[0], r[1], r[2], r[3], r[4]);
                }
            }
            lastResult = "vanilla-style title" + (s.extras > 0 ? " with " + s.extras + " mod buttons" : "") + " handed over to the real one ("
                    + screen.getClass().getSimpleName() + ")" + close;
            Log.info("Instant home: " + lastResult);
            finishHandOver(screen, s);
            return;
        }
        if (s == null || !screen.getClass().getName().equals(s.screenClass)) {
            lastResult = "first screen was " + screen.getClass().getSimpleName() + ", not the recorded one";
            Log.info("Instant home: " + lastResult);
            finishHandOver(screen, s);
            return;
        }
        if (s.fbW != mc.getWindow().getWidth() || s.fbH != mc.getWindow().getHeight()) {
            lastResult = "the window has another size than the recording by now";
            Log.info("Instant home: " + lastResult);
            finishHandOver(screen, s);
            return;
        }
        int hovered = hoveredWidget(s, mouseX, mouseY);
        int[] r = Instant.proof(fb, hovered, Float.isNaN(lastYaw) ? 0f : lastYaw, lastMillis, lastBlinkMillis);
        coverFrames++;
        double waited = (System.nanoTime() - coverStart) / 1e9;
        if (r != null && r[0] == 0) {
            lastResult = String.format(Locale.ROOT, "hand-over identical (%dx%d pixels compared, real frame %d, %.2f s after loading)",
                    s.fbW, s.fbH, coverFrames, waited);
            Log.info("Instant home: " + lastResult);
            Instant.proofPassed();
            recordNeeded = false;
            finishHandOver(screen, s);
        } else if (r != null && Instant.clickWaiting()) {
            // The player already clicked: the click runs now on the real screen rather than after the proof window.
            lastResult = String.format(Locale.ROOT, "hand-over at once for a queued click (%d pixels still differed, %.1f s)", r[0], waited);
            Log.info("Instant home: " + lastResult);
            finishHandOver(screen, s);
        } else if (r == null || waited > COVER_LIMIT_S) {
            lastResult = r == null ? "hand-over not proven" : String.format(Locale.ROOT,
                    "hand-over differed in %d pixels (%d,%d to %d,%d) for %.1f s", r[0], r[1], r[2], r[3], r[4], waited);
            Log.warn("Instant home: " + lastResult + "; the recording is dropped and recorded again (.antimatter/instant/proof-*.png)");
            Instant.dumpProof();
            Instant.proofFailed(r == null ? "no replay" : r[0] + " pixels");
            finishHandOver(screen, s);
        } else {
            // Not there yet (the real screen is still settling): the player keeps seeing the recorded screen.
            Instant.renderInGame(fb);
        }
    }

    private static boolean quitClicked(Minecraft mc) {
        if (!Instant.quitRequested()) {
            return false;
        }
        Log.info("Quit clicked on the instant home screen");
        GLFW.glfwHideWindow(mc.getWindow().getWindow());
        mc.stop();
        return true;
    }

    private static int hoveredWidget(Scene s, int mouseX, int mouseY) {
        for (int i = 0; i < s.widgets.size(); i++) {
            Scene.Widget w = s.widgets.get(i);
            if (mouseX >= w.x && mouseY >= w.y && mouseX < w.x + w.w && mouseY < w.y + w.h) {
                return i;
            }
        }
        return -1;
    }

    /** FancyMenu's own first-time element delays are 1 to 1.6 s on the large test modpack; 3 s leaves room for its fade. */
    private static final double COVER_LIMIT_S = 3.0;
    private static long coverStart;
    private static int coverFrames;

    private static void finishHandOver(Screen screen, Scene s) {
        boolean fromMenu = Instant.navActive();
        Instant.NavHandOver nav = InstantNavHandOver.capture();
        proofPending = false;
        Instant.setCovering(false);
        if (fromMenu && Deferred.pending() && s != null && Instant.keepTitleOnly()) {
            // The real screens take over now, but models still load: back on the real title, Create's goggles button
            // and every other mod's item icon would draw blank until then. The early title covers it meanwhile.
            titleCover = true;
        } else {
            Instant.release();
        }
        clickQueued(screen, s);
        if (nav != null) {
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> InstantNavHandOver.start(mc, screen, nav));
        }
    }

    /** The early title kept after an early menu handed over while loading ran (see finishHandOver). */
    private static boolean titleCover;
    private static boolean titleCoverLogged;

    /**
     * After the real frame: while loading still runs, the real title (back from the real screens the early menus handed
     * over to) is covered by the early title at this frame's inputs, so mods' item icons stay. Clicks go to the real
     * title underneath (the same buttons in the same places). Released once loading is done.
     */
    private static void coverTitle(Minecraft mc, Screen screen, GuiGraphics g) {
        if (!Deferred.pending()) {
            titleCover = false;
            Instant.release();
            if (titleCoverLogged) {
                Log.info("Instant home: loading done, the real title shows its own item icons now (early title cover ended)");
            }
            return;
        }
        if (!(screen instanceof TitleScreen) || mc.getOverlay() != null) {
            return;
        }
        g.flush();
        if (Instant.coverTitle(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING), lastYaw, lastMillis, lastBlinkMillis)) {
            if (!titleCoverLogged) {
                titleCoverLogged = true;
                Log.info("Instant home: the real title is covered by the early one until loading is done (item icons such as"
                        + " Create's goggles draw only then)");
            }
        } else {
            titleCover = false;
            Instant.release();
            Log.info("Instant home: early title cover ended (no early title for this window)");
        }
    }

    private static void clickQueued(Screen screen, Scene s) {
        int q = Instant.takeQueued();
        if (q < 0 || s == null || q >= s.widgets.size() || !(screen instanceof TitleScreen)) {
            return;
        }
        Scene.Widget w = s.widgets.get(q);
        for (GuiEventListener l : screen.children()) {
            if (l instanceof AbstractWidget aw && aw.visible && aw.active && aw.getX() == w.x && aw.getY() == w.y
                    && aw.getWidth() == w.w && aw.getHeight() == w.h) {
                double cx = w.x + w.w / 2.0, cy = w.y + w.h / 2.0;
                Log.info("Instant home: running the queued click on '" + w.label + "'");
                replay(screen, cx, cy);
                return;
            }
        }
        // A title screen laid out differently (a layout mod): the button with the same text, if there is one.
        for (GuiEventListener l : screen.children()) {
            if (!w.label.isEmpty() && l instanceof AbstractWidget aw && aw.visible && aw.active && aw.getMessage().getString().equals(w.label)) {
                double cx = aw.getX() + aw.getWidth() / 2.0, cy = aw.getY() + aw.getHeight() / 2.0;
                Log.info("Instant home: running the queued click on '" + w.label + "' (found by its text)");
                replay(screen, cx, cy);
                return;
            }
        }
        Log.info("Instant home: queued click on '" + w.label + "' dropped, the button is not there");
    }

    /** The early click on the real button, without its sound (it sounded when it was made). */
    private static void replay(Screen screen, double cx, double cy) {
        replayingClick = true;
        try {
            if (screen.mouseClicked(cx, cy, 0)) {
                screen.mouseReleased(cx, cy, 0);
            }
        } finally {
            replayingClick = false;
        }
    }

    // ---------------------------------------------------------------- recording

    private static void beforeScreen(Minecraft mc, Screen screen, float partial) {
        if (screen instanceof TitleScreen ts && mc.getOverlay() == null && !proofPending) {
            TitleExtras.maybeCapture(mc, ts, partial);
        }
        // Also recorded when the early window was not ours this launch (a pack that turned FML's window off can use it next time).
        if (!recordNeeded || proofPending || Instant.dir() == null || attempts >= 2) {
            return;
        }
        if (!(screen instanceof TitleScreen) || mc.getOverlay() != null || Deferred.pending()) {
            // Recorded once loading is done: while it runs the title draws item icons blank.
            titleFrames = 0;
            titleOpened = 0;
            if (rec != null) {
                abort("left the title screen while recording");
            }
            return;
        }
        if (rec == null) {
            // Record the settled screen: open for a while (layouts may fade or delay their elements).
            if (titleOpened == 0 || titleScreen != screen) {
                titleOpened = System.nanoTime();
                titleScreen = screen;
            }
            if (++titleFrames < 3 || System.nanoTime() - titleOpened < SETTLE_NANOS) {
                return;
            }
            if (refusedBefore()) {
                recordNeeded = false;
                return;
            }
            attempts++;
            rec = new Recording(mc, screen);
            rec.first(partial);
            if (rec.cap.refusal() != null) {
                refuse(rec.cap.refusal());
            }
        } else if (rec.screen != screen) {
            abort("the title screen was replaced while recording");
        } else if (System.nanoTime() - rec.t1 > STATIC_NANOS) {
            rec.second(partial);
            String why = rec.cap.refusal();
            if (why != null) {
                refuse(why);
                return;
            }
            String saved = Instant.saveVerified(rec.cap.scene, rec.basePixels, rec.baseMillis, rec.baseYaw, rec.currentSplash);
            Scene s = rec.cap.scene;
            rec.close();
            rec = null;
            recordNeeded = false;
            if (saved == null) {
                lastResult = String.format(Locale.ROOT, "recorded for the next launch: %d buttons, %d draws, %d textures (%.1f MB), replay self-test identical",
                        s.widgets.size(), s.opCount(), s.textures.size(), s.textureBytes() / 1e6);
                Instant.recorded(lastResult);
                try {
                    Files.deleteIfExists(Instant.dir().resolve("refused.txt"));
                } catch (Exception ignored) {
                    // harmless
                }
            } else {
                refuse(saved);
            }
        }
    }

    private static boolean refusedBefore() {
        try {
            Path f = Instant.dir().resolve("refused.txt");
            return Files.isRegularFile(f) && Files.readAllLines(f).get(0).equals(Instant.fingerprint());
        } catch (Exception e) {
            return false;
        }
    }

    private static void refuse(String why) {
        if (rec != null) {
            rec.close();
            rec = null;
        }
        recordNeeded = false;
        lastResult = "title screen not recordable: " + why;
        Instant.recorded(lastResult);
        try {
            Files.createDirectories(Instant.dir());
            Files.writeString(Instant.dir().resolve("refused.txt"), Instant.fingerprint() + "\n" + why + "\n");
        } catch (Exception ignored) {
            // retried next launch
        }
    }

    private static void abort(String why) {
        if (rec != null) {
            rec.close();
            rec = null;
        }
        capture = null;
        lastResult = "recording stopped: " + why;
        Log.info("Instant home: " + lastResult);
    }

    private static final class Recording {
        final Minecraft mc;
        final Screen screen;
        final GlCapture cap;
        final TextureTarget rt;
        final long t1 = System.nanoTime();
        ByteBuffer basePixels;
        float baseYaw;
        long baseMillis;
        int currentSplash = -1;
        List<byte[][]> texturesFirst;

        Recording(Minecraft mc, Screen screen) {
            pinYaw = Float.NaN;
            pinMillis = -1;
            this.mc = mc;
            this.screen = screen;
            Window w = mc.getWindow();
            int prevFb = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
            this.rt = new TextureTarget(w.getWidth(), w.getHeight(), true, Minecraft.ON_OSX);
            GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, prevFb);
            this.cap = Instant.startCapture(rt.frameBufferId);
        }

        void first(float partial) {
            Window w = mc.getWindow();
            Scene s = cap.scene;
            s.fingerprint = Instant.fingerprint();
            s.glRenderer = Instant.glKey();
            s.recordDate = LocalDate.now().toString();
            s.screenClass = screen.getClass().getName();
            s.fbW = w.getWidth();
            s.fbH = w.getHeight();
            s.winW = w.getScreenWidth();
            s.winH = w.getScreenHeight();
            s.guiW = w.getGuiScaledWidth();
            s.guiH = w.getGuiScaledHeight();
            s.guiScale = w.getGuiScale();
            s.barRows = (int) Math.max(1, Math.ceil(w.getGuiScale()));
            s.panoramaSpeed = mc.options.panoramaSpeed().get().floatValue();
            for (GuiEventListener l : screen.children()) {
                if (l instanceof AbstractWidget aw && aw.visible && aw.active) {
                    Scene.Widget sw = new Scene.Widget();
                    sw.x = aw.getX();
                    sw.y = aw.getY();
                    sw.w = aw.getWidth();
                    sw.h = aw.getHeight();
                    sw.label = aw.getMessage().getString();
                    sw.quit = aw.getMessage().getContents() instanceof TranslatableContents tc && tc.getKey().equals("menu.quit");
                    sw.action = BUTTON_ACTIONS.get(aw);
                    s.widgets.add(sw);
                }
            }
            withSavedState(() -> {
                splashSeen = false;
                s.frames.add(pass(-1, -1, partial));
                basePixels = Replayer.readPixels(rt.frameBufferId, s.fbW, s.fbH);
                baseYaw = lastYaw;
                baseMillis = lastMillis;
                s.pitch = lastPitch;
                boolean hadSplash = splashSeen;
                for (Scene.Widget sw : s.widgets) {
                    s.frames.add(pass(sw.x + sw.w / 2, sw.y + sw.h / 2, partial));
                }
                int[] elsewhere = outsideWidgets(s);
                if (elsewhere != null) {
                    List<Scene.Op> alt = pass(elsewhere[0], elsewhere[1], partial);
                    int diff = differs(basePixels);
                    if (diff != 0) {
                        String d = sameOps(s.frames.get(0), alt);
                        cap.refuse("the screen changes with the mouse position (" + diff + " pixels" + (d == null ? "" : ", " + d) + ")");
                    }
                }
                if (hadSplash && cap.refusal() == null) {
                    splashes(s);
                }
                if (cap.refusal() == null) {
                    blinkLooks(s, partial);
                }
                cap.finishTextures();
                texturesFirst = new ArrayList<>();
                for (Scene.Texture t : s.textures) {
                    texturesFirst.add(t.levels);
                }
            });
        }

        void second(float partial) {
            withSavedState(() -> {
                List<Scene.Op> again = pass(-1, -1, partial);
                int diff = differs(basePixels);
                if (diff != 0) {
                    String d = sameOps(cap.scene.frames.get(0), again);
                    cap.refuse("the screen animates (" + diff + " pixels differ a second later" + (d == null ? "" : ", " + d) + ")");
                }
            });
        }

        /** Pixels that differ between the last pass and {@code base}. */
        private int differs(ByteBuffer base) {
            Scene s = cap.scene;
            ByteBuffer now = Replayer.readPixels(rt.frameBufferId, s.fbW, s.fbH);
            return Replayer.compare(base, now, s.fbW, s.fbH, 0, null);
        }

        private void withSavedState(Runnable r) {
            PanoramaRendererAccess pano = (PanoramaRendererAccess) ScreenPanoramaAccess.antimatter$panorama();
            float spin = pano.antimatter$spin();
            int prevFb = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
            int[] vp = new int[4];
            glGetIntegerv(GL_VIEWPORT, vp);
            float[] clear = new float[4];
            glGetFloatv(GL_COLOR_CLEAR_VALUE, clear);
            float yaw = lastYaw, pitch = lastPitch;
            long millis = lastMillis;
            pinning = true;
            try {
                r.run();
            } finally {
                pinning = false;
                capture = null;
                pano.antimatter$setSpin(spin);
                GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, prevFb);
                GlStateManager._viewport(vp[0], vp[1], vp[2], vp[3]);
                RenderSystem.clearColor(clear[0], clear[1], clear[2], clear[3]);
                lastYaw = yaw;
                lastPitch = pitch;
                lastMillis = millis;
            }
        }

        /** One offscreen draw of the screen with the mouse at (mx, my), recorded. */
        private List<Scene.Op> pass(int mx, int my, float partial) {
            PanoramaRendererAccess pano = (PanoramaRendererAccess) ScreenPanoramaAccess.antimatter$panorama();
            float spin = pano.antimatter$spin();
            List<Scene.Op> ops = new ArrayList<>();
            rt.bindWrite(true);
            capture = cap;
            cap.begin(ops);
            RenderSystem.clearColor(0f, 0f, 0f, 0f);
            RenderSystem.clearDepth(1.0);
            RenderSystem.clear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            GuiGraphics g2 = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
            lastYaw = Float.NaN;
            try {
                ClientHooks.drawScreen(screen, g2, mx, my, partial);
                g2.flush();
            } finally {
                cap.end();
                capture = null;
                pano.antimatter$setSpin(spin);
            }
            checkPanorama(ops);
            return ops;
        }

        private void checkPanorama(List<Scene.Op> ops) {
            float[] want = new float[16];
            for (Scene.Op o : ops) {
                if (o.tag != Scene.TAG_PANORAMA) {
                    continue;
                }
                for (Scene.Uniform u : o.uniforms) {
                    if (u.name.equals("ModelViewMat") && u.f != null) {
                        Poses.panorama(o.panoPass, lastPitch, lastYaw).get(want);
                        for (int i = 0; i < 16; i++) {
                            if (Float.floatToRawIntBits(want[i]) != Float.floatToRawIntBits(u.f[i])) {
                                cap.refuse("panorama matrix not reproducible");
                                return;
                            }
                        }
                    }
                }
            }
        }

        /**
         * NeoForge's update mark blinks (the passes so far pinned its first look): one more pass with the other look, and
         * its draws go next to the first look's in every frame. The replay then draws the look the wall clock picks.
         */
        private void blinkLooks(Scene s, float partial) {
            if (s.frames.get(0).stream().noneMatch(o -> o.tag == Scene.TAG_BLINK)) {
                return;
            }
            blinkAlt = true;
            List<Scene.Op> alt;
            try {
                alt = pass(-1, -1, partial);
            } finally {
                blinkAlt = false;
            }
            List<Scene.Op> looks = new ArrayList<>();
            for (Scene.Op o : alt) {
                if (o.tag == Scene.TAG_BLINK) {
                    looks.add(o);
                }
            }
            for (List<Scene.Op> f : s.frames) {
                int at = -1;
                for (int i = 0; i < f.size(); i++) {
                    if (f.get(i).tag == Scene.TAG_BLINK) {
                        at = i;
                    }
                }
                if (at >= 0) {
                    f.addAll(at + 1, looks);
                }
            }
        }

        private void splashes(Scene s) {
            currentSplash = recordSplashes(mc, cap, rt, s);
        }

        private static int[] outsideWidgets(Scene s) {
            int[][] tries = {{s.guiW - 2, s.guiH / 2}, {1, s.guiH / 2}, {s.guiW / 2, 2}, {s.guiW - 2, 2}};
            for (int[] t : tries) {
                boolean inside = false;
                for (Scene.Widget w : s.widgets) {
                    if (t[0] >= w.x && t[1] >= w.y && t[0] < w.x + w.w && t[1] < w.y + w.h) {
                        inside = true;
                    }
                }
                if (!inside) {
                    return t;
                }
            }
            return null;
        }

        void close() {
            capture = null;
            int prevFb = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
            rt.destroyBuffers();
            GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, prevFb);
        }
    }

    /**
     * The splash line: today's, some other random lines for later launches, and the three dated ones, each drawn the way
     * the screen draws it and proven to come from its glyphs posed by {@link Poses#splash}. Returns the index of today's
     * line, or -1 (a refusal is noted on the capture).
     */
    static int recordSplashes(Minecraft mc, GlCapture cap, TextureTarget rt, Scene s) {
        int currentSplash = -1;
        float[] identity = new float[16];
        new Matrix4f().get(identity);
        for (int i = 0; i < 16; i++) {
            if (Float.floatToRawIntBits(identity[i]) != Float.floatToRawIntBits(splashBase[i])) {
                cap.refuse("splash drawn with a moved pose");
                return -1;
            }
        }
        System.arraycopy(splashBase, 0, s.splashBase, 0, 16);
        s.splashScreenW = splashW;
        s.splashColor = splashColor;
        List<String[]> lines = new ArrayList<>();
        String current = splashText;
        lines.add(new String[]{String.valueOf(Scene.SPLASH_CURRENT), current});
        List<String> pool = new ArrayList<>(((SplashManagerAccess) mc.getSplashManager()).antimatter$splashes());
        Collections.shuffle(pool);
        int n = 0;
        for (String line : pool) {
            if (n >= 12) {
                break;
            }
            if (!line.equals(current)) {
                lines.add(new String[]{String.valueOf(Scene.SPLASH_NORMAL), line});
                n++;
            }
        }
        lines.add(new String[]{String.valueOf(Scene.SPLASH_CHRISTMAS), "Merry X-mas!"});
        lines.add(new String[]{String.valueOf(Scene.SPLASH_NEW_YEAR), "Happy new year!"});
        lines.add(new String[]{String.valueOf(Scene.SPLASH_HALLOWEEN), "OOoooOOOoooo! Spooky!"});
        Font font = mc.font;
        for (String[] l : lines) {
            Scene.Splash sp = new Scene.Splash();
            sp.kind = Integer.parseInt(l[0]);
            sp.text = l[1];
            sp.fontWidth = font.width(sp.text);
            // As the screen draws it.
            rt.bindWrite(true);
            capture = cap;
            cap.begin(sp.ops);
            GuiGraphics g2 = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
            new SplashRenderer(sp.text).render(g2, splashW, font, splashColor);
            g2.flush();
            cap.end();
            long millis = lastMillis;
            // The same glyphs before the pose.
            List<Scene.Op> local = new ArrayList<>();
            cap.begin(local);
            cap.tag(Scene.TAG_SPLASH);
            SplashGlyphs.draw(mc, font, sp.text, splashColor);
            cap.end();
            capture = null;
            if (cap.refusal() != null) {
                return -1;
            }
            if (local.size() != sp.ops.size()) {
                cap.refuse("splash draws do not pair up");
                return -1;
            }
            Matrix4f pose = Poses.splash(s.splashBase, s.splashScreenW, sp.fontWidth, millis);
            for (int k = 0; k < local.size(); k++) {
                if (!unpose(s, sp.ops.get(k), local.get(k), pose)) {
                    cap.refuse("splash glyph positions not reproducible");
                    return -1;
                }
            }
            if (sp.kind == Scene.SPLASH_CURRENT) {
                currentSplash = s.splashes.size();
            }
            s.splashes.add(sp);
        }
        return currentSplash;
    }

    /** Takes the glyph positions before the pose from {@code local} and proves posing them gives {@code posed}. */
    private static boolean unpose(Scene s, Scene.Op posed, Scene.Op local, Matrix4f pose) {
        if (posed.type != Scene.OP_DRAW || local.type != Scene.OP_DRAW || posed.program != local.program) {
            return false;
        }
        Scene.Program p = s.programs.get(posed.program);
        int loc = -1;
        for (int i = 0; i < p.attribNames.length; i++) {
            if (p.attribNames[i].equals("Position")) {
                loc = p.attribLocs[i];
            }
        }
        int ai = -1;
        for (int i = 0; i < posed.attribs.length; i++) {
            if (posed.attribs[i].index == loc) {
                ai = i;
            }
        }
        if (ai < 0 || posed.attribs[ai].type != GL_FLOAT || posed.attribs[ai].size != 3) {
            return false;
        }
        Scene.Attrib a = posed.attribs[ai];
        Scene.Attrib b = local.attribs[ai];
        ByteBuffer pb = ByteBuffer.wrap(posed.buffers[a.buffer]).order(ByteOrder.nativeOrder());
        ByteBuffer lb = ByteBuffer.wrap(local.buffers[b.buffer]).order(ByteOrder.nativeOrder());
        int n = (pb.capacity() - (int) a.offset - 12) / a.stride + 1;
        int nl = (lb.capacity() - (int) b.offset - 12) / b.stride + 1;
        if (n != nl || n <= 0) {
            return false;
        }
        float[] l = new float[n * 3];
        for (int v = 0; v < n; v++) {
            int at = (int) b.offset + v * b.stride;
            l[v * 3] = lb.getFloat(at);
            l[v * 3 + 1] = lb.getFloat(at + 4);
            l[v * 3 + 2] = lb.getFloat(at + 8);
        }
        float[] out = new float[l.length];
        Poses.poseGlyphs(pose, l, out);
        for (int v = 0; v < n; v++) {
            int at = (int) a.offset + v * a.stride;
            for (int c = 0; c < 3; c++) {
                if (Float.floatToRawIntBits(pb.getFloat(at + c * 4)) != Float.floatToRawIntBits(out[v * 3 + c])) {
                    return false;
                }
            }
        }
        posed.local = l;
        posed.posAttrib = ai;
        posed.tag = Scene.TAG_SPLASH;
        return true;
    }

    /** Null when both op lists would draw the same pixels (the panorama angle and the splash glyphs may differ), else what differs. */
    static String sameOps(List<Scene.Op> a, List<Scene.Op> b) {
        if (a.size() != b.size()) {
            return "draw count " + a.size() + " vs " + b.size();
        }
        for (int k = 0; k < a.size(); k++) {
            String d = Scene.differs(a.get(k), b.get(k));
            if (d != null) {
                return "draw " + k + ": " + d;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- report

    public static List<String> report() {
        List<String> out = new ArrayList<>();
        if (!PRESENT) {
            out.add("Instant home: early part not loaded");
            return out;
        }
        if (!Feature.BOOT_INSTANT.on()) {
            out.add("Instant home: off");
            return out;
        }
        out.add("Instant home: " + Instant.status() + (Instant.wasSelected() ? "" : " (FML's early window was not ours this launch)"));
        out.add(String.format(Locale.ROOT, "  window %.2f s, home screen %.2f s, real title %.2f s, everything loaded %.2f s",
                Timeline.get("early.window"), Timeline.get("instant.home"), BootClock.boot("title"), Timeline.get(Timeline.END)));
        if (!lastResult.isEmpty()) {
            out.add("  " + lastResult);
        }
        String menu = Instant.menuMods();
        if (menu != null) {
            Scene sc = Instant.scene();
            out.add("  custom menu mod " + menu + ": " + (Instant.wasShownRecording() ? "showing recorded custom title"
                    : Instant.wasShownCustom() ? "showing its layout render" : "waiting for its screen (no vanilla-style title in this pack)"));
        }
        if (Instant.menuMods() != null && Instant.menuMods().contains("FancyMenu")) {
            out.add("  FancyMenu early title (boot.instantFancy): " + (Instant.fancyAllowed() ? "allowed, " : "not shown, ") + Instant.fancyWhy());
            if (!FancyCheck.result().isEmpty()) {
                out.add("  FancyMenu check this launch: " + FancyCheck.result());
            }
            if (!Instant.fancyAllowed()) {
                out.add("  Drippy early loading screen: " + (Instant.loadingAllowed() ? "shown instead, " : "not shown, ") + Instant.loadingWhy());
            }
            if (!FancyCheck.loadingResult().isEmpty()) {
                out.add("  Drippy check this launch: " + FancyCheck.loadingResult());
            }
        }
        out.add("  early menus (boot.instantNav): " + (!Feature.BOOT_INSTANT_NAV.on() ? "off" : Instant.navSummary()));
        if (Timeline.expectedEnd() > 0) {
            out.add(String.format(Locale.ROOT, "  bar weighted by last launch: everything loaded at %.2f s", Timeline.expectedEnd()));
        }
        return out;
    }

    /**
     * The splash glyphs without the pose. Its own class: passing the buffer source where vanilla's signature takes a
     * MultiBufferSource makes the verifier load that interface, and InstantHome itself is loaded from the Mixin plugin
     * (BootClock marks), before other mods' mixins into MultiBufferSource are prepared (Accelerated Rendering then
     * stops the game with "target was loaded too early"). This class is only loaded on the render thread.
     */
    private static final class SplashGlyphs {
        static void draw(Minecraft mc, Font font, String text, int splashColor) {
            net.minecraft.client.renderer.MultiBufferSource.BufferSource bs = mc.renderBuffers().bufferSource();
            font.drawInBatch(text, (float) (0 - font.width(text) / 2), -8.0F, 16776960 | splashColor, true, new Matrix4f(), bs,
                    Font.DisplayMode.NORMAL, 0, 15728880, font.isBidirectional());
            bs.endBatch();
        }
    }
}
