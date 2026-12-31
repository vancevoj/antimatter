package ee.vance.antimatter.modern;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.model.BufferBuilderModelAccess;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedSheetGlyph;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GlyphRenderState;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.locale.Language;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Text of the interface ({@code text.layout}). The game orders, measures and lays out every line of the HUD, the chat,
 * F3 and the menus anew in every frame, and then writes one quad after the other. Most lines are the same as in the
 * frame before. Here a line keeps its order and its width by its characters, its layout by place and colour, and from
 * the second frame on its finished vertices: the bytes the game's own code wrote for it, copied in one go. Texts whose
 * letters change by themselves (the obfuscated style, heads and pictures in a text) are left to the game. Render thread.
 */
public final class GuiText {
    private static final long KEEP = 2_000_000_000L;
    private static final int CHECKS = 200, VARIANTS = 6, MOST = 8192;

    /** One string: its characters in screen order, and its width. */
    private static final class Line {
        FormattedCharSequence order;
        int width = -1;
    }

    private static Map<String, Line> lines = new HashMap<>(), linesBefore = new HashMap<>();
    private static Reference2ObjectOpenHashMap<FormattedCharSequence, Kept> kept = new Reference2ObjectOpenHashMap<>(), keptBefore = new Reference2ObjectOpenHashMap<>();
    private static final Map<GpuTextureView, TextureSetup> SETUPS = new IdentityHashMap<>();
    private static GpuTextureView light;
    private static Language language;
    private static long turned;
    private static ByteBufferBuilder scratch;
    private static int checked, epoch;
    private static long written, copied, laid, laidAgain;

    private GuiText() {
    }

    private static boolean on() {
        return Feature.TEXT_LAYOUT.on() && RenderSystem.isOnRenderThread();
    }

    /** New fonts, or another choice of letters: nothing kept is true any more. */
    public static void forget() {
        if (!RenderSystem.isOnRenderThread()) {
            Minecraft.getInstance().execute(GuiText::forget);
            return;
        }
        ee.vance.antimatter.lane.Lane.join(); // the picture before may still be made of these
        epoch++;
        lines.clear();
        linesBefore.clear();
        kept.clear();
        keptBefore.clear();
        SETUPS.clear();
    }

    /** Counts how often everything was forgotten: widths kept elsewhere are as old as this number. */
    public static int epoch() {
        if (Language.getInstance() != language) {
            forget();
            language = Language.getInstance();
        }
        return epoch;
    }

    /** What nobody asked for in the last seconds goes. */
    public static void turn() {
        long now = System.nanoTime();
        if (now - turned < KEEP && lines.size() < MOST && kept.size() < MOST) return;
        turned = now;
        linesBefore = lines;
        lines = new HashMap<>();
        keptBefore = kept;
        kept = new Reference2ObjectOpenHashMap<>();
    }

    private static Line line(String text) {
        Language now = Language.getInstance();
        if (now != language) {
            forget();
            language = now;
        }
        Line l = lines.get(text);
        if (l == null) {
            l = linesBefore.remove(text);
            if (l == null) l = new Line();
            lines.put(text, l);
        }
        return l;
    }

    /** {@code Language.getVisualOrder} of a plain string. */
    public static FormattedCharSequence order(String text, java.util.function.Supplier<FormattedCharSequence> game) {
        if (!on()) return game.get();
        Line l = line(text);
        if (l.order == null) l.order = game.get();
        return l.order;
    }

    /** {@code Font.width} of a plain string, or -1 when it has to be measured. */
    public static int width(Font font, String text) {
        return text == null || !on() || font != Minecraft.getInstance().font ? -1 : line(text).width;
    }

    public static void measured(Font font, String text, int width) {
        if (text != null && on() && font == Minecraft.getInstance().font) line(text).width = width;
    }

    // ---------------------------------------------------------------- one text at one place

    static final class Kept implements Font.PreparedText {
        final float x, y;
        final int color, background;
        final boolean shadow, empty;
        final Font.PreparedText game;
        final ScreenRectangle bounds;
        /** The game chooses its letters anew every time. */
        final boolean changes;
        Kept next;
        final Matrix3x2f pose = new Matrix3x2f();
        boolean seen;
        Run[] runs;

        Kept(Font.PreparedText game, float x, float y, int color, boolean shadow, boolean empty, int background) {
            this.x = x;
            this.y = y;
            this.color = color;
            this.shadow = shadow;
            this.empty = empty;
            this.background = background;
            Steady s = new Steady();
            game.visit(s);
            changes = !s.steady;
            this.game = changes ? null : game;
            bounds = changes ? null : game.bounds();
        }

        boolean is(float x, float y, int color, boolean shadow, boolean empty, int background) {
            return this.x == x && this.y == y && this.color == color && this.shadow == shadow && this.empty == empty && this.background == background;
        }

        @Override
        public void visit(Font.GlyphVisitor visitor) {
            game.visit(visitor);
        }

        @Override
        public ScreenRectangle bounds() {
            return bounds;
        }
    }

    private static final class Steady implements Font.GlyphVisitor {
        boolean steady = true;

        @Override
        public void acceptRenderable(TextRenderable t) {
            if (t.getClass().getEnclosingClass() != BakedSheetGlyph.class || t instanceof TextRenderable.Styled s && s.style().isObfuscated()) steady = false;
        }
    }

    /** {@code Font.prepareText} for the interface. */
    public static Font.PreparedText prepare(Font font, FormattedCharSequence text, float x, float y, int color, boolean shadow, boolean empty, int background, Operation<Font.PreparedText> game) {
        if (!on() || font != Minecraft.getInstance().font) return game.call(font, text, x, y, color, shadow, empty, background);
        Kept first = kept.get(text);
        if (first == null && (first = keptBefore.remove(text)) != null) kept.put(text, first);
        int n = 0;
        for (Kept k = first; k != null; k = k.next, n++) {
            if (!k.is(x, y, color, shadow, empty, background)) continue;
            if (k.changes) return game.call(font, text, x, y, color, shadow, empty, background);
            laidAgain++;
            return k;
        }
        Font.PreparedText p = game.call(font, text, x, y, color, shadow, empty, background);
        laid++;
        Kept k = new Kept(p, x, y, color, shadow, empty, background);
        if (n < VARIANTS) k.next = first;
        kept.put(text, k);
        return k.changes ? p : k;
    }

    /** {@code GuiRenderer.prepareText}: every text becomes elements of its layer. */
    public static void elements(GuiRenderState state) {
        GpuTextureView now = Minecraft.getInstance().gameRenderer.lightmap();
        if (now != light) {
            light = now;
            SETUPS.clear();
            GuiFrame.forget();
        }
        state.forEachText(text -> {
            Font.PreparedText p = text.ensurePrepared();
            if (p instanceof Kept k && ready(k, text.pose)) {
                for (Run r : k.runs) state.addGlyphToCurrentLayer(r.at(text.scissor));
                return;
            }
            Matrix3x2fc pose = text.pose;
            ScreenRectangle scissor = text.scissor;
            p.visit(new Font.GlyphVisitor() {
                @Override
                public void acceptRenderable(TextRenderable t) {
                    state.addGlyphToCurrentLayer(new GlyphRenderState(pose, t, scissor));
                }
            });
        });
    }

    /** From the second frame at the same place on the vertices are kept. */
    private static boolean ready(Kept k, Matrix3x2fc pose) {
        if (!k.seen || !k.pose.equals(pose)) {
            k.pose.set(pose);
            k.seen = true;
            k.runs = null;
            return false;
        }
        if (k.runs == null) k.runs = write(k);
        else if (checked < CHECKS || (copied & 0xfffff) == 0) check(k);
        copied++;
        return Feature.TEXT_LAYOUT.on();
    }

    // ---------------------------------------------------------------- finished vertices

    /** Letters that follow each other from the same sheet of letters. */
    static final class Run {
        final GuiPipeline pipeline;
        final GpuTextureView sheet;
        final VertexFormat format;
        int[] data;
        int vertices;
        private Placed last;

        Run(GuiPipeline pipeline, GpuTextureView sheet) {
            this.pipeline = pipeline;
            this.sheet = sheet;
            format = pipeline.pipeline().getVertexFormatBinding(0);
        }

        Placed at(ScreenRectangle scissor) {
            Placed p = last;
            if (p == null || !java.util.Objects.equals(p.scissorArea, scissor)) last = p = new Placed(this, scissor);
            return p;
        }
    }

    static boolean isKept(Object element) {
        return element instanceof Placed;
    }

    private record Placed(Run run, ScreenRectangle scissorArea) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer to) {
            Run r = run;
            BufferBuilderModelAccess b = (BufferBuilderModelAccess) to;
            if (b.antimatter$mFormat() != r.format || !b.antimatter$mBuilding() || b.antimatter$mElementsToFill() != 0) throw new IllegalStateException("text goes into another format");
            int ints = r.data.length, size = ints * 4 / r.vertices;
            long p = b.antimatter$mBuffer().reserve(ints * 4);
            MemoryUtil.memIntBuffer(p, ints).put(r.data);
            b.antimatter$mSetVertices(b.antimatter$mVertices() + r.vertices);
            b.antimatter$mSetVertexPointer(p + ints * 4L - size);
        }

        @Override
        public GuiPipeline pipeline() {
            return run.pipeline;
        }

        @Override
        public TextureSetup textureSetup() {
            TextureSetup s = SETUPS.get(run.sheet);
            if (s == null) SETUPS.put(run.sheet, s = TextureSetup.singleTextureWithLightmap(run.sheet, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)));
            return s;
        }

        @Override
        public ScreenRectangle bounds() {
            return null;
        }
    }

    /** The game's own code writes the text once more, into memory of ours. */
    private static Run[] write(Kept k) {
        List<TextRenderable> all = new ArrayList<>();
        k.game.visit(new Font.GlyphVisitor() {
            @Override
            public void acceptRenderable(TextRenderable t) {
                all.add(t);
            }
        });
        List<Run> runs = new ArrayList<>(2);
        Matrix4f pose = new Matrix4f().mul(k.pose);
        if (scratch == null) scratch = new ByteBufferBuilder(1 << 16);
        for (int i = 0; i < all.size(); ) {
            Run r = new Run(all.get(i).guiPipeline(), all.get(i).textureView());
            BufferBuilder b = new BufferBuilder(scratch, PrimitiveTopology.QUADS, r.format);
            for (; i < all.size() && all.get(i).guiPipeline() == r.pipeline && all.get(i).textureView() == r.sheet; i++) all.get(i).render(pose, b, 15728880, true);
            try (MeshData m = b.build()) {
                if (m == null) continue;
                r.vertices = m.drawState().vertexCount();
                r.data = new int[m.vertexBuffer().remaining() / 4];
                MemoryUtil.memIntBuffer(MemoryUtil.memAddress(m.vertexBuffer()), r.data.length).get(r.data);
            }
            runs.add(r);
        }
        written++;
        return runs.toArray(Run[]::new);
    }

    /** Kept against fresh, at first often, later now and then. */
    private static void check(Kept k) {
        checked++;
        Run[] fresh = write(k);
        boolean same = fresh.length == k.runs.length;
        for (int i = 0; same && i < fresh.length; i++) same = fresh[i].pipeline == k.runs[i].pipeline && fresh[i].sheet == k.runs[i].sheet && Arrays.equals(fresh[i].data, k.runs[i].data);
        if (!same) Guard.disable(Feature.TEXT_LAYOUT, "a kept text differs from the game's");
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Interface text: %s, %d texts drawn from kept vertices, %d written, %d laid out, %d layouts used again, %d compared with the game's", Feature.TEXT_LAYOUT.on() ? "kept" : "off", copied, written, laid, laidAgain, checked);
    }
}
