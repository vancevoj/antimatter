package ee.vance.antimatter.boot;

import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.SpaceProvider;
import com.mojang.blaze3d.font.UnbakedGlyph;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.client.gui.font.AllMissingGlyphProvider;
import net.minecraft.client.gui.font.FontOption;
import net.minecraft.client.gui.font.glyphs.SpecialGlyphs;
import net.minecraft.client.gui.font.providers.BitmapProvider;
import net.minecraft.client.gui.font.providers.UnihexProvider;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Which characters a font has and how wide they are: the game walks through all of them (over a hundred thousand for the large font, for
 * every font that uses it) on the game thread when a font is put in. Here that list is made by the thread that loaded the font.
 */
public final class FontPrep {
    /** What {@code FontSet.selectProviders} finds out for one list of providers. */
    public record Selected(List<GlyphProvider.Conditional> providers, Set<FontOption> options, List<GlyphProvider> active, Int2ObjectMap<IntList> byWidth) {
        boolean fits(List<GlyphProvider.Conditional> p, Set<FontOption> o) {
            if (p.size() != providers.size() || !o.equals(options)) return false;
            for (int i = 0; i < p.size(); i++) if (p.get(i) != providers.get(i)) return false;
            return true;
        }
    }

    private static final List<Selected> READY = new ArrayList<>();
    /** The options the fonts are loaded for, read on the game thread when the loading begins. */
    private static volatile Set<FontOption> options;

    private FontPrep() {
    }

    public static void begin(Set<FontOption> o) {
        options = o;
        synchronized (READY) {
            READY.clear();
        }
    }

    /** @param list the providers in the order of the files, the fallback first */
    public static void prepare(List<GlyphProvider.Conditional> list) {
        Set<FontOption> o = options;
        if (o == null) return;
        Selected s = select(new ArrayList<>(list).reversed(), o);
        synchronized (READY) {
            READY.add(s);
        }
    }

    public static Selected take(List<GlyphProvider.Conditional> providers, Set<FontOption> o) {
        synchronized (READY) {
            for (int i = 0; i < READY.size(); i++) if (READY.get(i).fits(providers, o)) return READY.remove(i);
        }
        return null;
    }

    public static void done() {
        options = null;
        synchronized (READY) {
            READY.clear();
        }
    }

    /** These have all their characters in memory: asking for each of them once beforehand does nothing. */
    public static boolean nothingToWarm(List<GlyphProvider.Conditional> list) {
        for (GlyphProvider.Conditional c : list) {
            Class<?> k = c.provider().getClass();
            if (k != BitmapProvider.class && k != UnihexProvider.class && k != SpaceProvider.class && k != AllMissingGlyphProvider.class && k != LateFont.class) return false;
        }
        return true;
    }

    /** The game's own rule: the first provider that has a character gives it; providers nobody needs are left out. */
    static Selected select(List<GlyphProvider.Conditional> providers, Set<FontOption> options) {
        IntSet supported = new IntOpenHashSet();
        List<GlyphProvider> selected = new ArrayList<>();
        Set<GlyphProvider> used = new HashSet<>();
        for (GlyphProvider.Conditional c : providers) {
            if (!c.filter().apply(options)) continue;
            selected.add(c.provider());
            if (c.provider() instanceof LateFont l && !l.there()) used.add(l);   // asked for a character it waits for the file
            else supported.addAll(c.provider().getSupportedGlyphs());
        }
        Int2ObjectMap<IntList> byWidth = new Int2ObjectOpenHashMap<>();
        supported.forEach(codepoint -> {
            for (GlyphProvider p : selected) {
                if (p instanceof LateFont l && !l.there()) continue;
                UnbakedGlyph g = p.getGlyph(codepoint);
                if (g != null) {
                    used.add(p);
                    if (g.info() != SpecialGlyphs.MISSING) byWidth.computeIfAbsent(Mth.ceil(g.info().getAdvance(false)), w -> new IntArrayList()).add(codepoint);
                    break;
                }
            }
        });
        return new Selected(providers, options, selected.stream().filter(used::contains).toList(), byWidth);
    }
}
