package ee.vance.antimatter.fx;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.EmptyGlyph;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import net.minecraft.util.StringDecomposer;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Text layout cache ({@code text.layout}, T0). Vanilla draws every character of every string through a sink that, per
 * character, looks up the font set, the glyph info (with the fishy-glyph filter), the baked glyph, reads the style's
 * bold, colour, italic, strikethrough and underline, asks the buffer source for the glyph's buffer, and only then
 * writes the quad. For a string or a sequence drawn again (signs, chat lines, the HUD, name tags of standing
 * entities), all of that is the same as last time: here it is kept per string (the same characters and styles always
 * decompose the same way) and per sequence object (re-read every time and compared character by character, style by
 * style, so a sequence whose content changes is laid out again). Drawing from a layout makes the same glyph calls with
 * the same floats in the same order, the same effects (strikethrough, underline, background) and the same buffer
 * requests (a repeated request for the same type on vanilla's buffer source returns the same buffer, so it is made
 * once per run of glyphs of one type). Obfuscated text is laid out fresh each time with the same random glyph calls.
 * A string or sequence is kept from its second sighting on. Font reloads drop everything.
 */
public final class TextLayout {
    public static long hits;
    public static long misses;
    public static long fresh;
    public static long glyphs;
    /** Bumped whenever a font set reloads or closes: every cached glyph is stale then. */
    public static volatile int generation;
    private static int ready;
    private static boolean bypass;
    /** Strings kept per font (LRU); sequences kept per font (dropped together when full): a sign wall is thousands. */
    private static final int MAX = 4096;
    private static final int MAX_SEQ = 16384;

    /** Implemented by the Font mixin. */
    public interface Host {
        FontSet antimatter$fontSet(ResourceLocation font);

        boolean antimatter$fishy();

        Caches antimatter$caches();
    }

    /** Per font: layouts by string and by sequence object, plus what was seen once. */
    public static final class Caches {
        int gen = -1;
        final LinkedHashMap<String, Layout> strings = new LinkedHashMap<>(256, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Layout> e) {
                return size() > MAX;
            }
        };
        final LinkedHashMap<String, Boolean> seenStrings = new LinkedHashMap<>(256, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) {
                return size() > 4 * MAX;
            }
        };
        final IdentityHashMap<FormattedCharSequence, Layout> seqs = new IdentityHashMap<>();
        final IdentityHashMap<FormattedCharSequence, Boolean> seenSeqs = new IdentityHashMap<>();

        void clear() {
            strings.clear();
            seenStrings.clear();
            seqs.clear();
            seenSeqs.clear();
        }
    }

    static final class Layout {
        int n;
        int[] cps;
        Style[] styles;
        BakedGlyph[] glyph;
        float[] advance;
        float[] boldOffset;
        float[] shadowOffset;
        int[] color;
        byte[] flags;
        boolean random;
    }

    private static final byte BOLD = 1;
    private static final byte ITALIC = 2;
    private static final byte STRIKE = 4;
    private static final byte UNDERLINE = 8;
    private static final byte EMPTY = 16;
    private static final byte COLOR = 32;

    // characters of the current draw
    private static int count;
    private static int[] cps = new int[64];
    private static Style[] styles = new Style[64];
    private static final FormattedCharSink COLLECT = (index, style, cp) -> {
        if (count == cps.length) {
            cps = java.util.Arrays.copyOf(cps, count * 2);
            styles = java.util.Arrays.copyOf(styles, count * 2);
        }
        cps[count] = cp;
        styles[count] = style;
        count++;
        return true;
    };

    private TextLayout() {
    }

    /** True when this call must run vanilla's body (self-test reference, off, foreign hooks, other thread). */
    public static boolean vanilla(Font font) {
        return bypass || !Feature.TEXT_LAYOUT.on() || font.getClass() != Font.class || !RenderSystem.isOnRenderThread() || (ready <= 0 && !ready(font));
    }

    /** {@code Font.renderText} for a string or a sequence; returns the end x as vanilla does. */
    public static float render(Font font, Object text, float x, float y, int color, boolean dropShadow, Matrix4f pose, MultiBufferSource buffer,
                               Font.DisplayMode mode, int backgroundColor, int light) {
        Host host = (Host) font;
        Caches c = host.antimatter$caches();
        if (c.gen != generation) {
            c.clear();
            c.gen = generation;
        }
        Layout l;
        if (text instanceof String s) {
            l = c.strings.get(s);
            if (l == null) {
                count = 0;
                StringDecomposer.iterateFormatted(s, Style.EMPTY, COLLECT);
                l = build(host, false);
                if (!l.random && c.seenStrings.put(s, Boolean.TRUE) != null) {
                    c.strings.put(s, l);
                }
                misses++;
            } else {
                hits++;
            }
        } else {
            FormattedCharSequence seq = (FormattedCharSequence) text;
            count = 0;
            seq.accept(COLLECT);
            l = c.seqs.get(seq);
            if (l != null && !matches(l)) {
                l = null;
            }
            if (l == null) {
                l = build(host, true);
                if (!l.random) {
                    if (c.seenSeqs.put(seq, Boolean.TRUE) != null) {
                        if (c.seqs.size() >= MAX_SEQ) {
                            c.seqs.clear();
                        }
                        c.seqs.put(seq, l);
                    } else if (c.seenSeqs.size() > 2 * MAX_SEQ) {
                        c.seenSeqs.clear();
                    }
                }
                misses++;
            } else {
                hits++;
            }
        }
        if (l.random) {
            fresh++;
        }
        return draw(host, l, x, y, color, dropShadow, pose, buffer, mode, backgroundColor, light);
    }

    private static boolean matches(Layout l) {
        if (l.n != count) {
            return false;
        }
        for (int i = 0; i < count; i++) {
            if (l.cps[i] != cps[i] || (l.styles[i] != styles[i] && !l.styles[i].equals(styles[i]))) {
                return false;
            }
        }
        return true;
    }

    /** The per-character lookups of vanilla's sink, in its order, once. */
    private static Layout build(Host host, boolean keepChars) {
        Layout l = new Layout();
        int n = count;
        l.n = n;
        l.glyph = new BakedGlyph[n];
        l.advance = new float[n];
        l.boldOffset = new float[n];
        l.shadowOffset = new float[n];
        l.color = new int[n];
        l.flags = new byte[n];
        if (keepChars) {
            l.cps = java.util.Arrays.copyOf(cps, n);
            l.styles = java.util.Arrays.copyOf(styles, n);
        }
        boolean fishy = host.antimatter$fishy();
        for (int i = 0; i < n; i++) {
            Style style = styles[i];
            int cp = cps[i];
            FontSet fontset = host.antimatter$fontSet(style.getFont());
            GlyphInfo info = fontset.getGlyphInfo(cp, fishy);
            BakedGlyph baked;
            if (style.isObfuscated() && cp != 32) {
                baked = fontset.getRandomGlyph(info);
                l.random = true;
            } else {
                baked = fontset.getGlyph(cp);
            }
            boolean bold = style.isBold();
            TextColor tc = style.getColor();
            byte f = 0;
            if (bold) {
                f |= BOLD;
            }
            if (style.isItalic()) {
                f |= ITALIC;
            }
            if (style.isStrikethrough()) {
                f |= STRIKE;
            }
            if (style.isUnderlined()) {
                f |= UNDERLINE;
            }
            if (baked instanceof EmptyGlyph) {
                f |= EMPTY;
            }
            if (tc != null) {
                f |= COLOR;
                l.color[i] = tc.getValue();
            }
            l.flags[i] = f;
            l.glyph[i] = baked;
            l.boldOffset[i] = bold ? info.getBoldOffset() : 0.0F;
            l.shadowOffset[i] = info.getShadowOffset();
            l.advance[i] = info.getAdvance(bold);
        }
        return l;
    }

    /** {@code StringRenderOutput.accept} for every character, then {@code finish}: the same arithmetic, the same calls. */
    private static float draw(Host host, Layout l, float x0, float y, int color, boolean dropShadow, Matrix4f pose, MultiBufferSource buffer,
                              Font.DisplayMode mode, int backgroundColor, int light) {
        float dim = dropShadow ? 0.25F : 1.0F;
        float r = (float) (color >> 16 & 0xFF) / 255.0F * dim;
        float g = (float) (color >> 8 & 0xFF) / 255.0F * dim;
        float b = (float) (color & 0xFF) / 255.0F * dim;
        float a = (float) (color >> 24 & 0xFF) / 255.0F;
        boolean sameSource = buffer.getClass() == MultiBufferSource.BufferSource.class;
        RenderType lastType = null;
        VertexConsumer vc = null;
        List<BakedGlyph.Effect> effects = null;
        float x = x0;
        int n = l.n;
        glyphs += n;
        for (int i = 0; i < n; i++) {
            byte f = l.flags[i];
            float fr;
            float fg;
            float fb;
            if ((f & COLOR) != 0) {
                int c = l.color[i];
                fr = (float) (c >> 16 & 0xFF) / 255.0F * dim;
                fg = (float) (c >> 8 & 0xFF) / 255.0F * dim;
                fb = (float) (c & 0xFF) / 255.0F * dim;
            } else {
                fr = r;
                fg = g;
                fb = b;
            }
            boolean bold = (f & BOLD) != 0;
            if ((f & EMPTY) == 0) {
                BakedGlyph glyph = l.glyph[i];
                float f5 = bold ? l.boldOffset[i] : 0.0F;
                float f4 = dropShadow ? l.shadowOffset[i] : 0.0F;
                RenderType type = glyph.renderType(mode);
                if (!sameSource || type != lastType) {
                    vc = buffer.getBuffer(type);
                    lastType = type;
                }
                boolean italic = (f & ITALIC) != 0;
                // Font.renderChar
                float gx = x + f4;
                float gy = y + f4;
                glyph.render(italic, gx, gy, pose, vc, fr, fg, fb, a, light);
                if (bold) {
                    glyph.render(italic, gx + f5, gy, pose, vc, fr, fg, fb, a, light);
                }
            }
            float f6 = l.advance[i];
            float f7 = dropShadow ? 1.0F : 0.0F;
            if ((f & STRIKE) != 0) {
                if (effects == null) {
                    effects = new ArrayList<>();
                }
                effects.add(new BakedGlyph.Effect(x + f7 - 1.0F, y + f7 + 4.5F, x + f7 + f6, y + f7 + 4.5F - 1.0F, 0.01F, fr, fg, fb, a));
            }
            if ((f & UNDERLINE) != 0) {
                if (effects == null) {
                    effects = new ArrayList<>();
                }
                effects.add(new BakedGlyph.Effect(x + f7 - 1.0F, y + f7 + 9.0F, x + f7 + f6, y + f7 + 9.0F - 1.0F, 0.01F, fr, fg, fb, a));
            }
            x += f6;
        }
        // StringRenderOutput.finish
        if (backgroundColor != 0) {
            float ba = (float) (backgroundColor >> 24 & 0xFF) / 255.0F;
            float br = (float) (backgroundColor >> 16 & 0xFF) / 255.0F;
            float bg = (float) (backgroundColor >> 8 & 0xFF) / 255.0F;
            float bb = (float) (backgroundColor & 0xFF) / 255.0F;
            if (effects == null) {
                effects = new ArrayList<>();
            }
            effects.add(new BakedGlyph.Effect(x0 - 1.0F, y + 9.0F, x + 1.0F, y - 1.0F, 0.01F, br, bg, bb, ba));
        }
        if (effects != null) {
            BakedGlyph white = host.antimatter$fontSet(Style.DEFAULT_FONT).whiteGlyph();
            VertexConsumer ev = buffer.getBuffer(white.renderType(mode));
            for (BakedGlyph.Effect e : effects) {
                white.renderEffect(e, pose, ev, light);
            }
        }
        return x;
    }

    private static synchronized boolean ready(Font font) {
        if (ready != 0) {
            return ready > 0;
        }
        String own = Foreign.touchingAny(Set.of("renderText", "drawInternal", "renderChar", "drawInBatch", "drawInBatch8xOutline", "getFontSet"),
                "net.minecraft.client.gui.Font");
        if (own == null) {
            own = Foreign.touchingAny(Set.of(), "net.minecraft.client.gui.Font$StringRenderOutput");
        }
        if (own == null) {
            own = Foreign.touchingAny(Set.of("getGlyph", "getGlyphInfo", "getRandomGlyph", "whiteGlyph"), "net.minecraft.client.gui.font.FontSet");
        }
        if (own == null) {
            own = Foreign.touchingAny(Set.of("iterateFormatted", "iterate", "feedChar"), "net.minecraft.util.StringDecomposer");
        }
        if (own != null) {
            ready = -1;
            Guard.disable(Feature.TEXT_LAYOUT, "another mod changes text drawing (" + own + ")");
            return false;
        }
        ready = 1; // the self-test may turn it off again
        try {
            String why = TextSelfTest.run(font);
            if (why != null) {
                ready = -1;
                Guard.disable(Feature.TEXT_LAYOUT, "self-test differs from vanilla: " + why);
                return false;
            }
            Log.info("Text layout cache on: self-test matched vanilla byte for byte (" + TextSelfTest.cases + " draws)");
        } catch (Throwable t) {
            ready = -1;
            Guard.fail(Feature.TEXT_LAYOUT, t);
            return false;
        }
        return true;
    }

    /** Runs {@code body} with the fast path off (the self-test's vanilla reference). */
    static void vanillaRun(Runnable body) {
        boolean prev = bypass;
        bypass = true;
        try {
            body.run();
        } finally {
            bypass = prev;
        }
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "text layout cache %s: %d draws from a layout, %d laid out (%d obfuscated), %d glyphs",
                Feature.TEXT_LAYOUT.on() && ready >= 0 ? "on" : "off", hits, misses, fresh, glyphs);
    }
}
