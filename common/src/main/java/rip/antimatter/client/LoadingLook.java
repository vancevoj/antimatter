package rip.antimatter.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import rip.antimatter.core.Config;
import rip.antimatter.core.ForeignPatches;
import rip.antimatter.core.Log;
import rip.antimatter.early.Glow;
import rip.antimatter.early.GlowLoading;
import rip.antimatter.early.Tint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Puts {@link GlowLoading} into the game's loading screen. When it goes and how it fades stays the game's. Render thread. */
public final class LoadingLook implements Glow.Canvas {
    public static final int BLACK = 0xFF000000;
    /** What makes the picture there, by its names in both kinds of sources. */
    private static final Set<String> DRAWN = Set.of("render", "drawProgressBar", "renderProgressBar", "<clinit>");
    private static final Map<Class<?>, Boolean> FREE = new HashMap<>();
    private static boolean failed;

    private final Matrix4f place;
    private final VertexConsumer to;
    private final float pixel;

    private LoadingLook(Matrix4f place, VertexConsumer to, float pixel) {
        this.place = place;
        this.to = to;
        this.pixel = pixel;
    }

    /** Not when another mod draws into this screen: then it stays as that mod wants it. */
    public static boolean on() {
        return on(LoadingOverlay.class);
    }

    /** Also for a loader's own loading screen. */
    public static boolean on(Class<?> screen) {
        return Config.loadingScreen && !failed && FREE.computeIfAbsent(screen, LoadingLook::free);
    }

    private static boolean free(Class<?> screen) {
        String canvas = GuiGraphics.class.getName().replace('.', '/');
        try {
            for (var hit : ForeignPatches.hits(screen.getName(), DRAWN)) {
                if (hit.boundaryOnly() && !hit.cancellable() && !hit.desc().contains(canvas)) continue;   // it only wants to know when
                Log.info("The loading screen stays Minecraft's: " + hit + " changes it");
                return false;
            }
        } catch (Throwable t) {
            Log.error("The loading screen stays Minecraft's", t);
            return false;
        }
        return true;
    }

    /** With the alpha that is set just now. All of it is one draw. */
    public static void draw(GlowLoading look, GuiGraphics g, float progress) {
        float[] c = RenderSystem.getShaderColor();
        float alpha = c[3];
        RenderSystem.setShaderColor(1, 1, 1, 1);
        draw(look, g.bufferSource(), g.pose().last().pose(), (float) (1 / Minecraft.getInstance().getWindow().getGuiScale()), g.guiWidth(), g.guiHeight(), progress, alpha, false);
        RenderSystem.setShaderColor(1, 1, 1, alpha);
    }

    /** {@code black}: with a black window behind it. */
    public static void draw(GlowLoading look, MultiBufferSource.BufferSource to, Matrix4f place, float pixel, float width, float height, float progress, float alpha, boolean black) {
        try {
            LoadingLook c = new LoadingLook(place, to.getBuffer(RenderType.guiOverlay()), pixel);
            if (black) c.quad(0, 0, width, height, BLACK, BLACK, BLACK, BLACK);
            look.draw(c, width, height, progress, alpha, Minecraft.getInstance().options.hideLightningFlash().get());
        } catch (RuntimeException e) {
            failed = true;
            Log.error("The loading screen stays Minecraft's", e);
        }
        to.endBatch(RenderType.guiOverlay());
    }

    @Override
    public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
        to.addVertex(place, x0, y0, 0).setColor(Tint.light(tl)).endVertex();
        to.addVertex(place, x0, y1, 0).setColor(Tint.light(bl)).endVertex();
        to.addVertex(place, x1, y1, 0).setColor(Tint.light(br)).endVertex();
        to.addVertex(place, x1, y0, 0).setColor(Tint.light(tr)).endVertex();
    }

    @Override
    public void text(String s, float x, float y, float scale, int argb) {
        throw new UnsupportedOperationException();   // the font may not be there yet
    }

    @Override
    public int width(String s) {
        return 0;
    }

    @Override
    public float pixel() {
        return pixel;
    }
}
