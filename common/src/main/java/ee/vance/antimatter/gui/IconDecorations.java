package ee.vance.antimatter.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import ee.vance.antimatter.mixin.gui.BufferBuilderAccessor;
import ee.vance.antimatter.mixin.gui.BufferSourceAccessor;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.ItemDecoratorHandler;
import net.neoforged.neoforge.client.GlStateBackup;
import org.lwjgl.system.MemoryUtil;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Keeps vanilla item decorations (count text, durability bar, cooldown) in the GUI buffer source while icons are
 * queued, so a full container draws its icons and its counts in a few draws instead of two per slot.
 *
 * <p>Exact by construction: the decorations' screen rectangle is read from the vertices they wrote. A later icon
 * whose rectangle touches a deferred decoration flushes first, so wherever pixels are shared the draw order is
 * vanilla's; where nothing is shared, order cannot change a pixel. Deferred decorations draw right after the queued
 * icons at every flush point, before anything else. Items with mod decorators ({@code IItemDecorator}) are not
 * deferred.
 */
public final class IconDecorations {
    private static MultiBufferSource.BufferSource source;
    /** Builder -> vertex count right after the last deferral: the source holds only our decorations while it matches. */
    private static final IdentityHashMap<BufferBuilder, Integer> SNAPSHOT = new IdentityHashMap<>();
    private static final IdentityHashMap<BufferBuilder, Integer> AT_BEGIN = new IdentityHashMap<>();
    private static final GlStateBackup PROBE = new GlStateBackup();
    private static int[] rects = new int[64];
    private static int rectCount;
    private static Object emptyDecorators;

    private IconDecorations() {
    }

    /** True when deferral starts: the caller then sets its GuiGraphics to managed mode for the decorations. */
    // ink box of vanilla's count text in GUI units: glyph quads carry transparent padding past their ink, which the
    // text shader discards, so the quads' bounds would make every neighbour look overlapped
    private static boolean hasInk;
    private static float inkX0;
    private static float inkY0;
    private static float inkX1;
    private static float inkY1;

    public static boolean begin(MultiBufferSource.BufferSource src, ItemStack stack, org.joml.Matrix4f pose,
                                net.minecraft.client.gui.Font font, int x, int y, @javax.annotation.Nullable String text) {
        if (IconBatch.pending == 0 || IconAtlas.capturing) {
            return false;
        }
        if (emptyDecorators == null) {
            emptyDecorators = ItemDecoratorHandler.of(ItemStack.EMPTY);
        }
        if (ItemDecoratorHandler.of(stack) != emptyDecorators || !onlyOurs(src)) {
            return false;
        }
        RenderSystem.backupGlState(PROBE);
        if (!IconBatch.sameAmbientAsBatch(PROBE)) {
            return false;
        }
        var mc = net.minecraft.client.Minecraft.getInstance();
        hasInk = (stack.getCount() != 1 || text != null) && font == mc.font && !mc.options.forceUnicodeFont().get()
                && pose.m00() == 1f && pose.m11() == 1f && pose.m01() == 0f && pose.m10() == 0f;
        if (hasInk) {
            // vanilla: drawString(s, x + 19 - 2 - width, y + 6 + 3, ..., shadow); bitmap glyph ink lies inside the
            // advance box, the shadow one pixel right and down: [x + 17 - width, x + 17) x [y + 9, y + 18)
            String str = text == null ? String.valueOf(stack.getCount()) : text;
            int w = font.width(str);
            inkX0 = pose.m30() + x + 17 - w;
            inkX1 = pose.m30() + x + 17;
            inkY0 = pose.m31() + y + 9;
            inkY1 = pose.m31() + y + 18;
        }
        source = src;
        AT_BEGIN.clear();
        for (BufferBuilder b : started(src).values()) {
            AT_BEGIN.put(b, vertices(b));
        }
        return true;
    }

    /** Records the rectangle the decorations covered. False: the caller must flush now (bounds unknown). */
    public static boolean end(MultiBufferSource.BufferSource src) {
        if (source != src) {
            // A nested flush (count text and durability bar switch the shared buffer) already drew and dropped this
            // deferral: what follows the switch is not tracked, so do what vanilla does and flush now.
            return false;
        }
        Map<net.minecraft.client.renderer.RenderType, BufferBuilder> started = startedTyped(src);
        int s = IconAtlas.scale();
        for (Map.Entry<net.minecraft.client.renderer.RenderType, BufferBuilder> e : started.entrySet()) {
            BufferBuilder b = e.getValue();
            BufferBuilderAccessor a = (BufferBuilderAccessor) b;
            if (!a.antimatter$building()) {
                return false;
            }
            int to = a.antimatter$vertices();
            int from = AT_BEGIN.getOrDefault(b, 0);
            if (to <= from) {
                continue;
            }
            int size = a.antimatter$vertexSize();
            int pos = a.antimatter$offsets()[VertexFormatElement.POSITION.id()];
            if (pos < 0) {
                return false;
            }
            float minX = Float.MAX_VALUE;
            float minY = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE;
            float maxY = -Float.MAX_VALUE;
            long last = a.antimatter$vertexPointer();
            for (int k = from; k < to; k++) {
                long p = last - (long) (to - 1 - k) * size + pos;
                float x = MemoryUtil.memGetFloat(p);
                float y = MemoryUtil.memGetFloat(p + 4);
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
            }
            boolean text = e.getKey().name.contains("text");
            if (text && hasInk && minX >= inkX0 - 4 && maxX <= inkX1 + 4 && minY >= inkY0 - 4 && maxY <= inkY1 + 4) {
                // nothing but the count string: its ink box, exact pixel edges
                addRect((int) Math.floor(inkX0 * s), (int) Math.floor(inkY0 * s), (int) Math.ceil(inkX1 * s), (int) Math.ceil(inkY1 * s));
            } else {
                // vertex bounds plus a pixel: rasterization never reaches past them
                addRect((int) Math.floor(minX * s) - 1, (int) Math.floor(minY * s) - 1, (int) Math.ceil(maxX * s) + 1,
                        (int) Math.ceil(maxY * s) + 1);
            }
        }
        SNAPSHOT.clear();
        for (BufferBuilder b : started.values()) {
            SNAPSHOT.put(b, vertices(b));
        }
        return true;
    }

    private static void addRect(int x0, int y0, int x1, int y1) {
        if (rectCount * 4 + 4 > rects.length) {
            rects = java.util.Arrays.copyOf(rects, rects.length * 2);
        }
        int o = rectCount * 4;
        rects[o] = x0;
        rects[o + 1] = y0;
        rects[o + 2] = x1;
        rects[o + 3] = y1;
        rectCount++;
    }

    /** True when the source holds nothing, or nothing but decorations we deferred. */
    public static boolean onlyOurs(MultiBufferSource.BufferSource src) {
        Map<?, BufferBuilder> started = started(src);
        if (started.isEmpty()) {
            clear();
            return true;
        }
        if (src != source || started.size() != SNAPSHOT.size()) {
            return false;
        }
        for (BufferBuilder b : started.values()) {
            Integer n = SNAPSHOT.get(b);
            if (n == null || n != vertices(b)) {
                return false;
            }
        }
        return true;
    }

    /** Top-left pixel rectangle [x0, x1) x [y0, y1) against every deferred decoration. */
    static boolean overlaps(int x0, int y0, int x1, int y1) {
        for (int i = 0; i < rectCount; i++) {
            int o = i * 4;
            if (x0 < rects[o + 2] && rects[o] < x1 && y0 < rects[o + 3] && rects[o + 1] < y1) {
                return true;
            }
        }
        return false;
    }

    static boolean pending() {
        return source != null && rectCount > 0;
    }

    /** Draws deferred decorations (inside IconBatch.flush, right after the icons). */
    static void drawDeferred() {
        MultiBufferSource.BufferSource src = source;
        if (src != null && rectCount > 0) {
            // exactly what vanilla's flush after each decoration does (guiOverlay fills rely on depth test off);
            // anything else in the source would have been flushed by that same call
            RenderSystem.disableDepthTest();
            src.endBatch();
            RenderSystem.enableDepthTest();
        }
        clear();
    }

    public static void clear() {
        rectCount = 0;
        SNAPSHOT.clear();
        source = null;
    }

    private static Map<net.minecraft.client.renderer.RenderType, BufferBuilder> startedTyped(MultiBufferSource.BufferSource src) {
        return ((BufferSourceAccessor) src).antimatter$started();
    }

    private static Map<?, BufferBuilder> started(MultiBufferSource.BufferSource src) {
        return ((BufferSourceAccessor) src).antimatter$started();
    }

    private static int vertices(BufferBuilder b) {
        return ((BufferBuilderAccessor) b).antimatter$vertices();
    }
}
