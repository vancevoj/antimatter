package rip.antimatter.start;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.textures.GpuTexture;
import rip.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Next to other mods: takes the picture of the title for the next start ({@link StartShot}). The title is drawn once more between two frames, on
 * nothing and never shown, and in the next frame again with the mouse on every button. Not twice in one frame: Essential draws its messages over the
 * screen from the second time on.
 */
public final class TitleShots {
    /** After the title has come up, in nanoseconds. Once more later: some mods finish their part of it only after a while. */
    private static final long[] WHEN = {400_000_000L, 4_000_000_000L};
    private static final Map<String, String> KNOWN = Map.of("options.language", "icon/language", "options.accessibility", "icon/accessibility", "gui.friends.open", "friends/friends");

    private static Screen seen;
    private static long since;
    private static int taken, width, height;
    private static boolean broken;
    private static volatile int last;
    /** The one that is being made: its second half follows in the next frame. */
    private static Half half;
    /** Set while the title is drawn for its picture, and what was met then. */
    private static boolean busy, lit, behind, splash;

    private TitleShots() {
    }

    private record Half(Path game, int w, int h, int scale, boolean behind, boolean splash, List<StartShot.Spot> spots, int[][] got) {
    }

    /** At the head of every frame of the game. */
    static void frame(Minecraft mc) {
        Path game = Start.shots;
        if (game == null || broken) return;
        Screen s = mc.gui.screen();
        if (!(s instanceof TitleScreen t) || t.fading || mc.level != null || mc.gui.overlay() != null) {
            seen = null;
            half = null;
            return;
        }
        RenderTarget to = mc.gameRenderer.mainRenderTarget();
        long now = System.nanoTime();
        if (s != seen || to.width != width || to.height != height) {
            seen = s;
            half = null;
            since = now;
            taken = 0;
            width = to.width;
            height = to.height;
        }
        if (half == null && (taken == WHEN.length || now - since < WHEN[taken]) || s.getFocused() != null || mc.getWindow().isIconified() || mc.getWindow().getWidth() != width || mc.getWindow().getHeight() != height) return;
        try {
            if (half == null) {
                taken++;
                List<StartShot.Spot> spots = new ArrayList<>();
                for (GuiEventListener l : s.children()) if (l instanceof AbstractWidget b && b.visible && b.active && b.getWidth() > 0) spots.add(new StartShot.Spot(name(b, spots.size()), b.getX(), b.getY(), b.getWidth(), b.getHeight()));
                draw(mc, s, false);
                Half h = half = new Half(game, width, height, mc.getWindow().getGuiScale(), behind, splash, spots, new int[2][]);
                read(to.getColorTexture(), width, height, px -> h.got[0] = px);
            } else {
                Half h = half;
                half = null;
                draw(mc, s, true);
                read(to.getColorTexture(), width, height, px -> {
                    h.got[1] = px;
                    Thread.ofPlatform().daemon().name("Antimatter title").start(() -> keep(h));
                });
            }
        } catch (Throwable e) {
            broken = true;
            Log.info("Start: no picture of the title for the next start: " + e);
        }
    }

    /** The title alone: no messages of the game or of a mod over it, the mouse nowhere or everywhere. */
    private static void draw(Minecraft mc, Screen s, boolean on) {
        double x = mc.mouseHandler.xpos, y = mc.mouseHandler.ypos;
        behind = splash = false;
        busy = true;
        lit = on;
        try {
            mc.mouseHandler.xpos = mc.mouseHandler.ypos = -10_000;
            GuiRenderState all = mc.gameRenderer.gameRenderState().guiRenderState;
            all.reset();
            s.extractRenderStateWithTooltipAndSubtitles(new GuiGraphicsExtractor(mc, all, -10_000, -10_000));
            mc.gameRenderer.render();
        } finally {
            busy = lit = false;
            mc.mouseHandler.xpos = x;
            mc.mouseHandler.ypos = y;
        }
    }

    /** What the card has drawn, with its alpha, top row first. */
    private static void read(GpuTexture t, int w, int h, Consumer<int[]> to) {
        if (t.getFormat().blockSize() != 4) throw new IllegalStateException("colours of the kind " + t.getFormat());
        GpuBuffer b = RenderSystem.getDevice().createBuffer(() -> "Antimatter title", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) w * h * 4);
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(t, b, 0L, 0);
        RenderSystem.queueFencedTask(() -> {
            int[] px = new int[w * h];
            try (b; var v = b.map(true, false)) {
                ByteBuffer d = v.data();
                for (int y = 0; y < h; y++) for (int x = 0, from = (h - 1 - y) * w * 4, o = y * w; x < w; x++) px[o + x] = d.getInt(from + x * 4);
            }
            to.accept(px);
        });
    }

    private static void keep(Half s) {
        try {
            for (int[] g : s.got) {
                if (s.behind) StartShot.straight(g);
                else for (int i = 0; i < g.length; i++) g[i] |= 0xFF000000;   // a mod has a background of its own: the picture is the whole window
            }
            StartShot shot = StartShot.of(s.w, s.h, s.scale, s.behind, s.splash, s.spots, s.got[0], s.got[1]);
            if (shot.covered()) {
                Log.info("Start: something lies over the title, its picture is not kept");
                return;
            }
            StartShot.Shelf shelf = StartShot.Shelf.of(s.game, Start.shotsFor);
            int now = (Arrays.hashCode(s.got[0]) * 31 + Arrays.hashCode(s.got[1])) * 31 + (shelf.key() + s.spots + s.scale).hashCode();
            if (now == last) shelf.again(s.w, s.h);
            else shelf.put(shot);
            last = now;
            Log.info("Start: the next start shows this title, " + s.w + "x" + s.h + ", " + s.spots.size() + " buttons");
        } catch (Throwable e) {
            broken = true;
            Log.info("Start: the picture of the title is not kept: " + e);
        }
    }

    /** Minecraft's own buttons by what they say, so the early title knows what they do. */
    private static String name(AbstractWidget b, int n) {
        String key = b.getMessage().getContents() instanceof TranslatableContents t ? t.getKey() : "";
        return KNOWN.getOrDefault(key, key.startsWith("menu.") ? key : "@" + n);
    }

    // ---- asked while the title is drawn (mixin/instant)

    /** Whether the panorama stays away. */
    public static boolean alone() {
        if (busy) behind = true;
        return busy;
    }

    /** The yellow line is another one at every start. */
    public static boolean line() {
        if (busy) splash = true;
        return busy;
    }

    /** Hints beside the mouse are of this moment. */
    public static boolean busy() {
        return busy;
    }

    public static boolean lit() {
        return lit;
    }
}
