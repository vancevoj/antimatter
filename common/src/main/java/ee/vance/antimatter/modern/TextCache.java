package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.model.BufferBuilderModelAccess;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedSheetGlyph;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Math;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;

/**
 * Text in the world: signs, name tags, text displays ({@code text.layout}). The game looks up every glyph, makes an
 * object for it and puts its four corners into the buffer value by value, for every text in every frame. A text that
 * was drawn before is the same rectangles again: they are recorded once from the game's own drawing (without a place in
 * the world) and written in one go, moved by the text's pose with the same arithmetic. The first texts, and now and
 * then one later, are compared with the game's own, byte for byte. Texts with glyphs that change by themselves
 * (obfuscated, player heads, sprites) are always the game's. Render thread.
 */
public final class TextCache {
    private static final int SIZE = 28, MARK = 0x00120034, CHECKS = 64, BUCKETS = 1 << 11;
    private static final boolean LITTLE = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final Matrix4f NOWHERE = new Matrix4f();

    /** A text's rectangles: stretches of one material each, five numbers and a colour per corner. */
    public static final class Layout {
        RenderType[] types = new RenderType[2];
        int[] ends = new int[2];
        int runs, corners;
        float[] at;
        int[] colors;
    }

    /** Where vertices of a material go. */
    public interface Into {
        VertexConsumer antimatter$into(RenderType type);
    }

    private static final class Entry {
        final FormattedCharSequence text;
        final float x, y;
        final int color, back, outline;
        final boolean shadow;
        final Font.DisplayMode mode;
        Entry next;
        Layout layout;
        /** Glyphs of this text change by themselves: never kept. */
        boolean loose;
        int used;

        Entry(TextFeatureRenderer.Content.Text t, Font.DisplayMode mode) {
            text = t.string();
            x = t.x();
            y = t.y();
            color = t.color();
            back = t.backgroundColor();
            outline = t.outlineColor();
            shadow = t.dropShadow();
            this.mode = mode;
        }

        boolean is(TextFeatureRenderer.Content.Text t, Font.DisplayMode m) {
            return text == t.string() && x == t.x() && y == t.y() && color == t.color() && back == t.backgroundColor() && outline == t.outlineColor() && shadow == t.dropShadow() && mode == m;
        }
    }

    private static final Entry[] TABLE = new Entry[BUCKETS];
    private static int kept, group, checked;
    private static Font last;
    private static long hits, built, theirs, corners;

    private TextCache() {
    }

    public static boolean on() {
        return LITTLE && Feature.TEXT_LAYOUT.on();
    }

    /** Fonts were loaded again or their options changed: every glyph lies elsewhere now. */
    public static void fontsChanged() {
        if (kept > 0) Arrays.fill(TABLE, null);
        kept = 0;
        WIDTHS.clear();
        NAMES.clear();
    }

    /** One more list of texts to write; texts nobody asked for in a while are forgotten. */
    public static void group(Font font) {
        if (font != last) {
            fontsChanged();
            last = font;
        }
        if ((++group & 8191) != 0) return;
        for (int i = 0; i < BUCKETS; i++) {
            Entry before = null;
            for (Entry e = TABLE[i]; e != null; e = e.next) {
                if (group - e.used > 8192) {
                    if (before == null) TABLE[i] = e.next;
                    else before.next = e.next;
                    kept--;
                } else before = e;
            }
        }
    }

    /** The finished layout of this text; null: the game has to draw it. */
    public static Layout find(Font font, TextFeatureRenderer.Submit s) {
        if (!(s.content() instanceof TextFeatureRenderer.Content.Text t)) return null;
        int h = System.identityHashCode(t.string());
        h = (h ^ h >>> 15 ^ Float.floatToRawIntBits(t.y()) >>> 13 ^ s.displayMode().ordinal() * 7 ^ (t.color() >>> 24) * 131) & BUCKETS - 1; // the opacity too: a text display fades through all of them
        Entry e = TABLE[h];
        while (e != null && !e.is(t, s.displayMode())) e = e.next;
        if (e == null) { // seen for the first time: many texts are new in every frame and never come back
            e = new Entry(t, s.displayMode());
            e.used = group;
            e.next = TABLE[h];
            TABLE[h] = e;
            kept++;
            theirs++;
            return null;
        }
        e.used = group;
        if (e.loose) {
            theirs++;
            return null;
        }
        Layout l = e.layout;
        if (l == null) {
            l = e.layout = record(font, t, s.displayMode());
            built++;
            if (l == null) {
                e.loose = true;
                theirs++;
                return null;
            }
        }
        if (checked < CHECKS || (hits & 0x3fff) == 0) check(font, s, t, l);
        return Feature.TEXT_LAYOUT.on() ? l : null;
    }

    // ---- Texts in a row are written material by material. Within one material nothing changes its place, and the materials
    // come up in the order the game would meet them; it only does not go back and forth between them for every sign.
    private static RenderType[] heaps = new RenderType[8];
    private static int[] heads = new int[8], tails = new int[8];
    private static int heapCount, noteCount;
    private static Layout[] notedLayout = new Layout[256];
    private static TextFeatureRenderer.Submit[] notedText = new TextFeatureRenderer.Submit[256];
    private static int[] notedRun = new int[256], notedNext = new int[256];

    /** Notes the text down for {@link #flush}. */
    public static void note(Layout l, TextFeatureRenderer.Submit s) {
        for (int r = 0; r < l.runs; r++) {
            RenderType type = l.types[r];
            int h = 0;
            while (h < heapCount && heaps[h] != type) h++;
            if (noteCount == notedRun.length) {
                notedLayout = Arrays.copyOf(notedLayout, noteCount * 2);
                notedText = Arrays.copyOf(notedText, noteCount * 2);
                notedRun = Arrays.copyOf(notedRun, noteCount * 2);
                notedNext = Arrays.copyOf(notedNext, noteCount * 2);
            }
            int n = noteCount++;
            notedLayout[n] = l;
            notedText[n] = s;
            notedRun[n] = r;
            notedNext[n] = -1;
            if (h == heapCount) {
                if (h == heaps.length) {
                    heaps = Arrays.copyOf(heaps, h * 2);
                    heads = Arrays.copyOf(heads, h * 2);
                    tails = Arrays.copyOf(tails, h * 2);
                }
                heaps[h] = type;
                heads[h] = n;
                heapCount++;
            } else notedNext[tails[h]] = n;
            tails[h] = n;
        }
        hits++;
        corners += l.corners;
    }

    /** Writes what was noted down. */
    public static void flush(Into into) {
        for (int h = 0; h < heapCount; h++) {
            VertexConsumer to = into.antimatter$into(heaps[h]);
            for (int n = heads[h]; n >= 0; n = notedNext[n]) run(to, notedLayout[n], notedRun[n], notedText[n]);
            heaps[h] = null;
        }
        Arrays.fill(notedLayout, 0, noteCount, null);
        Arrays.fill(notedText, 0, noteCount, null);
        heapCount = noteCount = 0;
    }

    /** Writes the text at once, where the order of all texts counts. */
    public static void draw(Layout l, TextFeatureRenderer.Submit s, Into into) {
        for (int r = 0; r < l.runs; r++) run(into.antimatter$into(l.types[r]), l, r, s);
        hits++;
        corners += l.corners;
    }

    private static void run(VertexConsumer to, Layout l, int r, TextFeatureRenderer.Submit s) {
        int from = r == 0 ? 0 : l.ends[r - 1];
        if (to.getClass() != BufferBuilder.class || !write((BufferBuilder) to, l, from, l.ends[r], s.pose(), s.lightCoords())) slow(to, l, from, l.ends[r], s.pose(), s.lightCoords());
    }

    private static boolean write(BufferBuilder builder, Layout l, int from, int to, Matrix4fc m, int light) {
        BufferBuilderModelAccess b = (BufferBuilderModelAccess) builder;
        int n = to - from;
        if (b.antimatter$mFormat() != DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR || !b.antimatter$mBuilding() || b.antimatter$mElementsToFill() != 0 || b.antimatter$mVertices() + n > 0xffffff) return false;
        if (n == 0) return true;
        long p = b.antimatter$mBuffer().reserve(n * SIZE);
        float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m10 = m.m10(), m11 = m.m11(), m12 = m.m12(), m20 = m.m20(), m21 = m.m21(), m22 = m.m22(), m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
        float[] at = l.at;
        int[] colors = l.colors;
        for (int i = from, k = from * 5; i < to; i++, k += 5, p += SIZE) {
            float x = at[k], y = at[k + 1], z = at[k + 2];
            MemoryUtil.memPutFloat(p, Math.fma(m00, x, Math.fma(m10, y, Math.fma(m20, z, m30))));
            MemoryUtil.memPutFloat(p + 4, Math.fma(m01, x, Math.fma(m11, y, Math.fma(m21, z, m31))));
            MemoryUtil.memPutFloat(p + 8, Math.fma(m02, x, Math.fma(m12, y, Math.fma(m22, z, m32))));
            MemoryUtil.memPutFloat(p + 12, at[k + 3]);
            MemoryUtil.memPutFloat(p + 16, at[k + 4]);
            MemoryUtil.memPutInt(p + 20, light);
            MemoryUtil.memPutInt(p + 24, colors[i]);
        }
        b.antimatter$mSetVertices(b.antimatter$mVertices() + n);
        b.antimatter$mSetVertexPointer(p - SIZE);
        return true;
    }

    private static void slow(VertexConsumer to, Layout l, int from, int end, Matrix4fc m, int light) {
        for (int i = from, k = from * 5; i < end; i++, k += 5) to.addVertex(m, l.at[k], l.at[k + 1], l.at[k + 2]).setColor(ARGB.fromABGR(l.colors[i])).setUv(l.at[k + 3], l.at[k + 4]).setLight(light);
    }

    // ---------------------------------------------------------------- recording

    /** What the game draws for this text, corner by corner; null when it is not the same every time. */
    private static Layout record(Font font, TextFeatureRenderer.Content.Text t, Font.DisplayMode mode) {
        if (!t.string().accept((at, style, c) -> !style.isObfuscated())) return null; // not even tried: that would throw the font's dice
        Tape tape = new Tape();
        tape.mode = mode;
        play(font, t, tape);
        return tape.fits && tape.light && tape.n % 4 == 0 ? tape.done() : null;
    }

    /** TextFeatureRenderer.renderText. */
    private static void play(Font font, TextFeatureRenderer.Content.Text t, Tape tape) {
        if (t.outlineColor() == 0) {
            font.prepareText(t.string(), t.x(), t.y(), t.color(), t.dropShadow(), false, t.backgroundColor()).visit(tape);
            return;
        }
        Font.PreparedText outline = font.prepare8xTextOutline(t.string(), t.x(), t.y(), t.outlineColor()), text = font.prepareText(t.string(), t.x(), t.y(), t.color(), false, false, 0);
        tape.mode = Font.DisplayMode.NORMAL;
        outline.visit(tape);
        tape.mode = Font.DisplayMode.POLYGON_OFFSET;
        text.visit(tape);
    }

    private static class Tape implements Font.GlyphVisitor, VertexConsumer {
        final Layout l = new Layout();
        Font.DisplayMode mode;
        boolean fits = true, light = true;
        float[] at = new float[640];
        int[] colors = new int[128];
        int n;

        @Override
        public void acceptRenderable(TextRenderable r) {
            fits &= r.getClass().getNestHost() == BakedSheetGlyph.class;
            if (!fits) return;
            RenderType type = r.renderType(mode);
            if (l.runs == 0 || l.types[l.runs - 1] != type) {
                if (l.runs == l.ends.length) {
                    l.ends = Arrays.copyOf(l.ends, l.runs * 2);
                    l.types = Arrays.copyOf(l.types, l.runs * 2);
                }
                l.types[l.runs++] = type;
                fits &= type.format() == DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR;
            }
            r.render(NOWHERE, this, MARK, false);
            l.ends[l.runs - 1] = n;
        }

        Layout done() {
            l.corners = n;
            l.at = Arrays.copyOf(at, n * 5);
            l.colors = Arrays.copyOf(colors, n);
            return l;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (n == colors.length) {
                colors = Arrays.copyOf(colors, n * 2);
                at = Arrays.copyOf(at, n * 10);
            }
            at[n * 5] = x;
            at[n * 5 + 1] = y;
            at[n * 5 + 2] = z;
            n++;
            return this;
        }

        @Override
        public VertexConsumer setColor(int color) {
            colors[n - 1] = ARGB.toABGR(color);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return setColor(ARGB.color(a, r, g, b));
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            at[n * 5 - 2] = u;
            at[n * 5 - 1] = v;
            return this;
        }

        @Override
        public VertexConsumer setLight(int packed) {
            light &= packed == MARK;
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            fits = false;
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            light &= (u & 0xffff | v << 16) == MARK;
            return this;
        }

        @Override
        public VertexConsumer setUv3(float u, float v) {
            fits = false;
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            fits = false;
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            fits = false;
            return this;
        }
    }

    /** The kept text and the game's own, both really written: the same bytes. */
    private static void check(Font font, TextFeatureRenderer.Submit s, TextFeatureRenderer.Content.Text t, Layout l) {
        checked++;
        try (ByteBufferBuilder a = new ByteBufferBuilder(4096); ByteBufferBuilder b = new ByteBufferBuilder(4096)) {
            BufferBuilder game = new BufferBuilder(a, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR), ours = new BufferBuilder(b, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR);
            Tape tape = new Tape() {
                @Override
                public void acceptRenderable(TextRenderable r) {
                    r.render(s.pose(), game, s.lightCoords(), false);
                }
            };
            tape.mode = s.displayMode();
            play(font, t, tape);
            boolean same = true;
            for (int r = 0, from = 0; r < l.runs; from = l.ends[r++]) same &= write(ours, l, from, l.ends[r], s.pose(), s.lightCoords());
            try (MeshData m = game.build(); MeshData n = ours.build()) {
                same &= m == null ? n == null : n != null && m.vertexBuffer().equals(n.vertexBuffer());
            }
            if (!same) Guard.disable(Feature.TEXT_LAYOUT, "a text in the world came out different");
        } catch (Throwable x) {
            Guard.fail(Feature.TEXT_LAYOUT, x);
        }
    }

    // ---------------------------------------------------------------- measuring

    private static final Reference2IntOpenHashMap<FormattedCharSequence> WIDTHS = new Reference2IntOpenHashMap<>();

    static {
        WIDTHS.defaultReturnValue(-1);
    }

    /** A sign's line: the same object as long as the sign says the same. */
    public static int width(Font font, FormattedCharSequence line) {
        if (font != last) return font.width(line);
        int w = WIDTHS.getInt(line);
        if (w < 0) {
            if (WIDTHS.size() >= 16384) WIDTHS.clear();
            WIDTHS.put(line, w = font.width(line));
        }
        return w;
    }

    public record Name(int width, FormattedCharSequence line) {
    }

    private static final HashMap<Component, Name> NAMES = new HashMap<>();
    private static Language language;

    /** A name over a head: a new object in every frame, nearly always with the same content. */
    public static Name name(Font font, Component name) {
        Language now = Language.getInstance();
        if (now != language || font != last) {
            language = now;
            NAMES.clear();
            if (font != last) group(font);
        }
        Name n = NAMES.get(name);
        if (n == null) {
            n = new Name(font.width(name), name.getVisualOrderText());
            if (keys(name)) return n;
            if (NAMES.size() >= 2048) NAMES.clear();
            NAMES.put(name, n);
        }
        return n;
    }

    /** Whether the text names a key of the player's settings: it says something else when the key is changed, but counts as the same text. */
    private static boolean keys(Component c) {
        if (c.getContents() instanceof KeybindContents) return true;
        if (c.getContents() instanceof TranslatableContents t) for (Object a : t.getArgs()) if (a instanceof Component x && keys(x)) return true;
        for (Component x : c.getSiblings()) if (keys(x)) return true;
        return false;
    }

    public static String stats() {
        return String.format(Locale.ROOT, "World text: %s, %d texts from finished layouts (%.0f glyphs each), %d by the game, %d layouts made, %d kept, %d compared with the game's", on() ? "kept" : "off", hits, corners / 4.0 / java.lang.Math.max(1, hits), theirs, built, kept, checked);
    }
}
