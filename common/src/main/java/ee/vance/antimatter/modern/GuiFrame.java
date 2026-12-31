package ee.vance.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.gui.font.glyphs.BakedSheetGlyph;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.ColoredRectangleRenderState;
import net.minecraft.client.renderer.state.gui.GlyphRenderState;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.TiledBlitRenderState;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The whole interface ({@code gui.spriteBatch}). Between two game ticks nothing on it moves, and still the game sorts all
 * pieces, writes their vertices and sends them to the graphics card in every frame. Here the pieces of a frame are held
 * against those of the frame before. When all are the same twice in a row, their vertices go into a buffer that stays on
 * the graphics card, and as long as nothing changes the interface is drawn from there. Render thread.
 */
public final class GuiFrame {
    private static final int CHECKS = 60;
    private static final Object LAYER = new Object(), BLUR = new Object();
    private static Object[] now = new Object[256], before = new Object[256];
    private static int count, countBefore, same;
    private static boolean plain;

    private static List<GuiRenderer.Draw> draws;
    private static int blur;
    private static GpuBuffer buffer;
    private static byte[] bytes;
    private static boolean drawing, taking, checking;
    private static int checked;
    private static long frames, fromKept, taken;

    private GuiFrame() {
    }

    /** What the kept vertices were made with is gone. */
    public static void forget() {
        same = 0;
        countBefore = 0;
        drop();
    }

    private static void drop() {
        if (buffer != null) buffer.close();
        buffer = null;
        draws = null;
        bytes = null;
    }

    private static void put(Object o) {
        if (count == now.length) now = Arrays.copyOf(now, count * 2);
        now[count++] = o;
    }

    private static void elements(List<GuiElementRenderState> l) {
        if (l == null) return;
        for (int i = 0; i < l.size(); i++) {
            GuiElementRenderState e = l.get(i);
            if (!(e instanceof BlitRenderState || e instanceof ColoredRectangleRenderState || e instanceof TiledBlitRenderState || GuiText.isKept(e) || e instanceof GlyphRenderState g && g.renderable().getClass().getEnclosingClass() == BakedSheetGlyph.class)) plain = false;
            put(e);
        }
    }

    /** All pieces of the frame are known. True: it is drawn from the kept buffer, nothing has to be sorted or written. */
    public static boolean begin(GuiRenderState s) {
        drawing = taking = checking = false;
        if (!Feature.HUD_BATCH.on()) {
            forget();
            return false;
        }
        frames++;
        count = 0;
        plain = true;
        for (int i = 0; i < s.strata.size(); i++) {
            if (i == s.firstStratumAfterBlur) put(BLUR);
            for (GuiRenderState.Node n = s.strata.get(i); n != null; n = n.up) {
                put(LAYER);
                elements(n.elementStates);
                elements(n.glyphStates);
            }
        }
        boolean equal = plain && count == countBefore;
        for (int i = 0; equal && i < count; i++) equal = now[i] == before[i] || now[i].equals(before[i]);
        Object[] o = before;
        int c = countBefore;
        before = now;
        countBefore = plain ? count : 0;
        now = o;
        if (c > count) Arrays.fill(now, 0, c, null); // nothing of a menu that was closed stays reachable
        if (!equal) {
            same = 0;
            drop();
            return false;
        }
        same++;
        if (draws == null) {
            taking = same >= 2;
            return false;
        }
        if (checked < CHECKS || (fromKept & 0x3fff) == 0) {
            taking = checking = true;
            checked++;
            fromKept++;
            return false;
        }
        fromKept++;
        return drawing = true;
    }

    /** The draws of the kept interface before (or after) the blur of a menu, instead of making them. */
    public static void draws(List<GuiRenderer.Draw> to, boolean after) {
        if (after) to.addAll(draws.subList(blur, draws.size()));
        else to.addAll(draws.subList(0, blur));
    }

    /** Whether the vertices of this frame are to be kept. */
    public static boolean taking() {
        return taking;
    }

    /** The game has written all vertices and knows their places, and has not sent them yet. */
    public static void take(List<GuiRenderer.Draw> all, int firstAfterBlur, int size) {
        taking = false;
        byte[] b = new byte[size];
        List<GuiRenderer.Draw> list = new ArrayList<>(all);
        for (GuiRenderer.Draw d : list) {
            StagedVertexBuffer.Draw v = d.draw();
            if (v.quadSorting != null || v.primitiveTopology != PrimitiveTopology.QUADS) return;
            int at = v.vertexOffset;
            for (ByteBufferBuilder.Result r : v.vertexBufferSlices) {
                ByteBuffer from = r.byteBuffer();
                int n = from.remaining();
                from.get(b, at, n);
                at += n;
            }
        }
        if (checking) {
            boolean equal = Arrays.equals(b, bytes) && list.size() == draws.size() && Math.min(firstAfterBlur, list.size()) == blur;
            for (int i = 0; equal && i < list.size(); i++) {
                GuiRenderer.Draw x = list.get(i), y = draws.get(i);
                equal = x.pipeline() == y.pipeline() && x.textureSetup().equals(y.textureSetup()) && java.util.Objects.equals(x.scissorArea(), y.scissorArea()) && x.draw().vertexOffset == y.draw().vertexOffset && x.draw().indexCount == y.draw().indexCount;
            }
            if (!equal) {
                Guard.disable(Feature.HUD_BATCH, "the kept interface differs from the game's");
                forget();
            }
            return;
        }
        drop();
        ByteBuffer data = MemoryUtil.memAlloc(Math.max(1, size));
        try {
            data.put(b).flip();
            if (size == 0) return;
            buffer = RenderSystem.getDevice().createBuffer(() -> "Antimatter kept interface", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, data);
        } finally {
            MemoryUtil.memFree(data);
        }
        bytes = b;
        draws = list;
        blur = Math.min(firstAfterBlur, list.size());
        taken++;
    }

    /** Where the vertices of a draw are, or null: in the game's own buffer. */
    public static StagedVertexBuffer.ExecuteInfo place(StagedVertexBuffer.Draw d) {
        if (!drawing || d.isEmpty()) return null;   // the game knows an empty draw itself
        return new StagedVertexBuffer.ExecuteInfo(buffer, null, RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).type(), d.vertexOffset / d.format.getVertexSize(), 0, d.indexCount, PrimitiveTopology.QUADS);
    }

    public static boolean drawing() {
        return drawing;
    }

    /** The interface of this frame is on the screen. */
    public static void end() {
        drawing = taking = false;
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Interface as a whole: %d of %d frames drawn from the kept buffer, made %d times, %d compared with the game's", fromKept - checked, frames, taken, checked);
    }
}
