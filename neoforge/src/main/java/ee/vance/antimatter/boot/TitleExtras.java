package ee.vance.antimatter.boot;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.GlCapture;
import ee.vance.antimatter.early.Instant;
import ee.vance.antimatter.early.Replayer;
import ee.vance.antimatter.early.Scene;
import ee.vance.antimatter.mixin.instant.ScreenTooltipAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.language.IModFileInfo;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;

import static org.lwjgl.opengl.GL32C.*;

/**
 * What mods add to the title screen, for the vanilla-style early title of the next launches: their buttons and icons
 * (any widget added after {@code TitleScreen.init}, for example Create's goggles button), and NeoForge's blinking update
 * mark on the Mods button. Each is drawn alone offscreen, recorded like the full recording (every GL draw with its
 * state), plain and hovered, and kept in {@code .antimatter/instant/extras.bin}, with the game's own logo and splash line
 * draws (which the vanilla-style title rebuilds from the game's files only nearly exactly). The early side adds them to the
 * vanilla-style title laid out for the same window and GUI scale, while every mod they came from is still installed,
 * so they are there from the early screen's first frame. Their clicks are queued like the other early buttons and run
 * on the real button (found by its place) when the game is ready. Nothing per mod: whatever the title holds that the
 * vanilla-style title does not draw itself.
 */
final class TitleExtras {
    /** Widgets the title screen made itself (present at the end of its init, before mods' Init.Post listeners run). */
    private static final Set<AbstractWidget> OWN = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static Screen seen;
    private static long seenAt;
    private static boolean done;
    /**
     * The title must be open this long once loading is done, so mods that add things a little later are in. Short: a
     * player who clicks on at once still gets the extras recorded (they are also recorded on any later visit).
     */
    private static final long SETTLE_NANOS = 1_000_000_000L;

    private TitleExtras() {
    }

    static void noteOwn(Screen screen) {
        for (GuiEventListener l : screen.children()) {
            if (l instanceof AbstractWidget aw) {
                OWN.add(aw);
            }
        }
    }

    /** Once per launch, on a settled title: records the extras when the early side did not already have these. */
    static void maybeCapture(Minecraft mc, TitleScreen screen, float partial) {
        if (done || Instant.dir() == null) {
            return;
        }
        if (seen != screen || Deferred.pending()) {
            // Recorded once loading is done: while it runs the title draws item icons blank.
            seen = screen;
            seenAt = System.nanoTime();
            return;
        }
        if (System.nanoTime() - seenAt < SETTLE_NANOS) {
            return;
        }
        done = true;
        if (Instant.menuMods() != null) {
            // A pack with a menu mod never shows the vanilla-style title (its own title, or nothing), and its menu mod
            // may customize the Options screens too: the early ones keep the built-in layout there.
            return;
        }
        try {
            String r = ScreenExtras.capture(mc, screen);
            if (r != null) {
                Log.info("Instant home: " + r);
            }
        } catch (Throwable t) {
            Log.warn("Instant home: early Options screens not recorded: " + t);
        }
        try {
            String r = capture(mc, screen, partial);
            if (r != null) {
                Log.info("Instant home: title extras " + r);
            }
        } catch (Throwable t) {
            InstantHome.capture = null;
            InstantHome.pinBlink(false, false);
            Log.warn("Instant home: title extras not recorded: " + t);
        }
    }

    private static String capture(Minecraft mc, TitleScreen screen, float partial) throws Exception {
        Path file = Instant.dir().resolve("extras.bin");
        List<AbstractWidget> extra = new ArrayList<>();
        AbstractWidget mods = null;
        List<int[]> own = new ArrayList<>();
        for (GuiEventListener l : screen.children()) {
            if (!(l instanceof AbstractWidget aw) || !aw.visible) {
                continue;
            }
            if (OWN.contains(aw)) {
                own.add(new int[]{aw.getX(), aw.getY(), aw.getWidth(), aw.getHeight()});
                if (aw instanceof net.neoforged.neoforge.client.gui.widget.ModsButton) {
                    mods = aw;
                }
            } else {
                extra.add(aw);
            }
        }
        String moved = ownLayoutDiffers(screen, own);
        boolean mark = mods != null && markShown(mods);
        if (moved != null) {
            Files.deleteIfExists(file);
            return "not kept: " + moved;
        }
        boolean splash = ((ee.vance.antimatter.mixin.instant.TitleScreenAccess) screen).antimatter$splash() != null
                && !mc.options.hideSplashTexts().get();
        Window w = mc.getWindow();
        List<Scene.Widget> widgets = new ArrayList<>();
        for (AbstractWidget aw : extra) {
            Scene.Widget sw = new Scene.Widget();
            sw.x = aw.getX();
            sw.y = aw.getY();
            sw.w = aw.getWidth();
            sw.h = aw.getHeight();
            sw.label = aw.getMessage().getString();
            sw.action = InstantHome.BUTTON_ACTIONS.get(aw);
            sw.owner = owner(aw);
            widgets.add(sw);
        }
        if (Instant.extrasShow(screen.width, screen.height, widgets, mark)) {
            return null; // the early title had exactly these, in these places
        }
        int prevFb = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        int[] vp = new int[4];
        glGetIntegerv(GL_VIEWPORT, vp);
        float[] clear = new float[4];
        glGetFloatv(GL_COLOR_CLEAR_VALUE, clear);
        TextureTarget rt = new TextureTarget(w.getWidth(), w.getHeight(), true, Minecraft.ON_OSX);
        GlCapture cap = Instant.startCapture(rt.frameBufferId);
        Scene s = cap.scene;
        s.fingerprint = Instant.extrasKey();
        s.glRenderer = Instant.glKey();
        s.recordDate = java.time.LocalDate.now().toString();
        s.screenClass = screen.getClass().getName();
        s.fbW = w.getWidth();
        s.fbH = w.getHeight();
        s.winW = w.getScreenWidth();
        s.winH = w.getScreenHeight();
        s.guiW = w.getGuiScaledWidth();
        s.guiH = w.getGuiScaledHeight();
        s.guiScale = w.getGuiScale();
        s.widgets.addAll(widgets);
        ByteBuffer plainPixels;
        InstantHome.vanillaItems = true;
        try {
            List<Scene.Op> plain = new ArrayList<>();
            plainPixels = pass(mc, screen, rt, cap, extra, mods, -1, -1, partial, plain, s.fbW, s.fbH);
            s.frames.add(plain);
            for (AbstractWidget aw : extra) {
                List<Scene.Op> hov = new ArrayList<>();
                pass(mc, screen, rt, cap, extra, mods, aw.getX() + aw.getWidth() / 2, aw.getY() + aw.getHeight() / 2, partial, hov, s.fbW, s.fbH);
                s.frames.add(hov);
            }
            if (splash && cap.refusal() == null) {
                InstantHome.recordSplashes(mc, cap, rt, s);
            }
            cap.finishTextures();
        } finally {
            InstantHome.vanillaItems = false;
            InstantHome.capture = null;
            InstantHome.pinBlink(false, false);
            ((ScreenTooltipAccess) screen).antimatter$clearTooltip();
            GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, prevFb);
            GlStateManager._viewport(vp[0], vp[1], vp[2], vp[3]);
            RenderSystem.clearColor(clear[0], clear[1], clear[2], clear[3]);
        }
        String anchors = learnAnchors(mc, screen, extra, widgets);
        try {
            String why = cap.refusal();
            if (why == null && samplesFrame(s)) {
                why = "a draw reads the frame it draws into";
            }
            if (why != null) {
                Files.deleteIfExists(file);
                return "not recordable: " + why;
            }
            String saved = Instant.saveExtras(s, plainPixels, file);
            if (saved != null) {
                Files.deleteIfExists(file);
                return "not kept: " + saved;
            }
            StringBuilder b = new StringBuilder();
            for (Scene.Widget sw : widgets) {
                b.append(b.length() == 0 ? "" : ", ").append(sw.label.isEmpty() ? "icon button" : "'" + sw.label + "'")
                        .append(" (").append(sw.owner.isEmpty() ? "game" : sw.owner.startsWith("fingerprint:") ? "nested mod" : sw.owner).append(')');
            }
            if (mark) {
                b.append(b.length() == 0 ? "" : ", ").append("NeoForge's update mark");
            }
            b.append(b.length() == 0 ? "" : ", ").append("the game's logo").append(s.splashes.isEmpty() ? "" : " and " + s.splashes.size() + " splash lines");
            return String.format(Locale.ROOT, "recorded for the vanilla-style early title: %s; %d draws, %d textures (%.1f MB), self-test identical; %s",
                    b, s.opCount(), s.textures.size(), s.textureBytes() / 1e6, anchors);
        } finally {
            int keep = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
            rt.destroyBuffers();
            GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, keep);
        }
    }

    /**
     * One offscreen pass: every extra widget with the mouse at (mx, my), then the Mods button's update mark in both of
     * its looks (only the mark's draws are kept). Returns the pixels of the extra widgets alone (the self-test's
     * reference), before the Mods button is drawn.
     */
    private static ByteBuffer pass(Minecraft mc, TitleScreen screen, TextureTarget rt, GlCapture cap, List<AbstractWidget> extra,
                                   AbstractWidget mods, int mx, int my, float partial, List<Scene.Op> into, int fbW, int fbH) {
        rt.bindWrite(true);
        RenderSystem.clearColor(0f, 0f, 0f, 0f);
        RenderSystem.clearDepth(1.0);
        RenderSystem.clear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        GuiGraphics g = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
        InstantHome.capture = cap;
        cap.begin(into);
        try {
            for (int i = 0; i < extra.size(); i++) {
                // Each widget's draws tagged with its index: the early side moves them with the widget.
                cap.widgetIndex = i;
                cap.tag(Scene.TAG_WIDGET);
                extra.get(i).render(g, mx, my, partial);
                g.flush();
                cap.tag(Scene.TAG_NONE);
            }
            // The game's own logo draws: the vanilla-style title then shows them instead of its rebuilt ones.
            cap.tag(Scene.TAG_LOGO);
            ((ee.vance.antimatter.mixin.instant.TitleScreenAccess) screen).antimatter$logo().renderLogo(g, screen.width, 1.0F);
            g.flush();
            cap.tag(Scene.TAG_NONE);
        } finally {
            cap.end();
        }
        ByteBuffer pixels = Replayer.readPixels(rt.frameBufferId, fbW, fbH);
        if (mods != null) {
            List<Scene.Op> marks = new ArrayList<>();
            cap.begin(marks);
            try {
                for (int look = 0; look < 2; look++) {
                    InstantHome.pinBlink(true, look == 1);
                    mods.render(g, -1, -1, partial);
                    g.flush();
                }
            } finally {
                InstantHome.pinBlink(false, false);
                cap.end();
            }
            for (Scene.Op o : marks) {
                if (o.tag == Scene.TAG_BLINK) {
                    into.add(o);
                }
            }
        }
        InstantHome.capture = null;
        return pixels;
    }

    /**
     * Where each extra widget goes on any screen: the real title is laid out once more at 200 GUI units wider and
     * taller (what a window resize does: the screen's init and every mod's Init listeners), each widget's move there
     * tells which quarter of the screen it hangs from (a 200 unit change moves a widget anchored at width / 2 by 100),
     * then the title is laid out again at its own size. A widget whose move fits no quarter, or that changed size or
     * vanished, keeps no anchor (shown only at the recorded size).
     */
    private static String learnAnchors(Minecraft mc, TitleScreen screen, List<AbstractWidget> extra, List<Scene.Widget> widgets) {
        int w = screen.width, h = screen.height;
        int learned = 0;
        try {
            screen.init(mc, w + 200, h + 200);
            List<AbstractWidget> moved = new ArrayList<>();
            for (GuiEventListener l : screen.children()) {
                if (l instanceof AbstractWidget aw && aw.visible && !OWN.contains(aw)) {
                    moved.add(aw);
                }
            }
            List<AbstractWidget> free = new ArrayList<>(moved);
            for (int i = 0; i < widgets.size(); i++) {
                Scene.Widget sw = widgets.get(i);
                AbstractWidget a = extra.get(i), b = null;
                // The same widget in the second layout: same class and text, the first not taken yet (not by index:
                // a mod that adds a widget a frame later would shift every index).
                for (AbstractWidget c : free) {
                    if (c.getClass() == a.getClass() && c.getMessage().getString().equals(sw.label)) {
                        b = c;
                        break;
                    }
                }
                if (b == null || b.getWidth() != sw.w || b.getHeight() != sw.h) {
                    continue;
                }
                free.remove(b);
                int dx = b.getX() - sw.x, dy = b.getY() - sw.y;
                if (dx % 50 != 0 || dy % 50 != 0 || dx < 0 || dx > 200 || dy < 0 || dy > 200) {
                    continue;
                }
                sw.ax = dx / 50;
                sw.ay = dy / 50;
                sw.bx = sw.x - Scene.quarter(w, sw.ax);
                sw.by = sw.y - Scene.quarter(h, sw.ay);
                learned++;
            }
        } catch (Throwable t) {
            for (Scene.Widget sw : widgets) {
                sw.ax = -1;
                sw.ay = -1;
            }
            return "anchors not learned: " + t;
        } finally {
            screen.init(mc, w, h);
        }
        return learned + " of " + widgets.size() + " mod widgets placed for any window size";
    }

    /** On another title the frame's own attachments are another scene's: extras may not read them. */
    private static boolean samplesFrame(Scene s) {
        for (List<Scene.Op> f : s.frames) {
            for (Scene.Op o : f) {
                for (Scene.Tex t : o.tex) {
                    if (t.texture >= 0 && (t.texture == s.mainColorTex || t.texture == s.mainDepthTex)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** True when the Mods button draws NeoForge's update mark (its own cached status, as the real button shows it). */
    private static boolean markShown(AbstractWidget mods) {
        try {
            if (!net.neoforged.fml.loading.FMLConfig.getBoolConfigValue(net.neoforged.fml.loading.FMLConfig.ConfigValue.VERSION_CHECK)) {
                return false;
            }
            java.lang.reflect.Field f = mods.getClass().getDeclaredField("showNotification");
            f.setAccessible(true);
            Object st = f.get(mods);
            return st instanceof net.neoforged.fml.VersionChecker.Status vs && vs.shouldDraw();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Null when the title's own buttons sit where the vanilla-style title puts them (NeoForge 21.1's TitleScreen.init),
     * else what differs: a mod that moved or removed them changes the title in a way the vanilla-style one cannot show.
     */
    private static String ownLayoutDiffers(TitleScreen screen, List<int[]> own) {
        int w = screen.width, h = screen.height, l = h / 4 + 32;
        int cw = Minecraft.getInstance().font.width(net.minecraft.network.chat.Component.translatable("title.credits"));
        int[][] want = {{w / 2 - 100, l, 200, 20}, {w / 2 - 100, l + 24, 200, 20}, {w / 2 - 100, l + 48, 200, 20},
                {w / 2 - 100, l + 72, 200, 20}, {w / 2 - 124, l + 106, 20, 20}, {w / 2 - 100, l + 106, 98, 20},
                {w / 2 + 2, l + 106, 98, 20}, {w / 2 + 104, l + 106, 20, 20}, {w - cw - 2, h - 10, cw, 10}};
        List<String> have = new ArrayList<>();
        for (int[] r : own) {
            have.add(r[0] + "," + r[1] + "," + r[2] + "x" + r[3]);
        }
        List<String> need = new ArrayList<>();
        for (int[] r : want) {
            need.add(r[0] + "," + r[1] + "," + r[2] + "x" + r[3]);
        }
        Collections.sort(have);
        Collections.sort(need);
        return have.equals(need) ? null : "the title's own buttons are not where the vanilla-style title has them (" + have + ")";
    }

    /**
     * The file name in mods/ of the mod a widget's class belongs to ("" for the game and NeoForge); a mod nested in
     * another jar is tied to this exact mod set instead ("fingerprint:...").
     */
    private static String owner(Object widget) {
        String module = widget.getClass().getModule().getName();
        if (module == null || module.equals("minecraft") || module.equals("neoforge")) {
            return "";
        }
        try {
            Path mods = FMLPaths.MODSDIR.get().toAbsolutePath().normalize();
            for (IModFileInfo f : ModList.get().getModFiles()) {
                if (!module.equals(f.getFile().getSecureJar().name())) {
                    continue;
                }
                Path p = f.getFile().getFilePath();
                if (p.getFileSystem() == mods.getFileSystem() && mods.equals(p.toAbsolutePath().normalize().getParent())) {
                    return p.getFileName().toString();
                }
                break;
            }
        } catch (Throwable ignored) {
            // tied to the whole mod set below
        }
        return "fingerprint:" + Instant.fingerprint();
    }
}
