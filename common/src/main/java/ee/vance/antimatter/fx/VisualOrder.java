package ee.vance.antimatter.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Names, scores and other components that are built anew in every frame ({@code text.layout}): the order of their
 * characters on screen depends only on the pieces of text, their styles and the language, so equal pieces get the same
 * sequence object, and with it the layouts and vertices kept for that object. Render thread.
 */
public final class VisualOrder {
    private static final int MOST = 2048, CHECKS = 256, LONGEST = 256;
    private static Map<Key, FormattedCharSequence> now = new HashMap<>(), before = new HashMap<>();
    private static long hits, misses;
    private static int checked;

    /** The pieces a component visits. */
    private static final class Key implements FormattedText.StyledContentConsumer<Boolean> {
        private final Language language;
        private Object[] pieces = new Object[4];
        private int used, hash;

        Key(Language language, FormattedText text) {
            this.language = language;
            text.visitUnbounded(this, Style.EMPTY);
            int h = System.identityHashCode(language);
            for (int i = 0; i < used; i += 2) h = (31 * h + of((Style) pieces[i])) * 31 + pieces[i + 1].hashCode();
            hash = h;
        }

        /** What styles differ in most of the time; the game's own hash makes a dozen objects. */
        private static int of(Style s) {
            return (s.getColor() == null ? 7 : s.getColor().getValue()) * 8 + (s.isBold() ? 1 : 0) + (s.isItalic() ? 2 : 0) + (s.isUnderlined() ? 4 : 0);
        }

        @Override
        public Optional<Boolean> accept(Style style, String text) {
            if (used >= LONGEST) return Optional.of(true);
            if (used == pieces.length) pieces = Arrays.copyOf(pieces, used * 2);
            pieces[used++] = style;
            pieces[used++] = text;
            return Optional.empty();
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && k.hash == hash && k.language == language && Arrays.equals(k.pieces, 0, k.used, pieces, 0, used);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private VisualOrder() {
    }

    /** {@code language.getVisualOrder(text)} for a component that does not know its own order yet. */
    public static FormattedCharSequence kept(Language language, MutableComponent text, Supplier<FormattedCharSequence> game) {
        if (!Feature.TEXT_LAYOUT.on() || !RenderSystem.isOnRenderThread() || language.getClass() != ClientLanguage.class) return game.get();
        Key key = new Key(language, text);
        if (key.used >= LONGEST) return game.get();
        FormattedCharSequence s = now.get(key);
        if (s == null && (s = before.remove(key)) != null) now.put(key, s);
        if (s != null) {
            hits++;
            if (checked < CHECKS) check(s, game.get());
            return s;
        }
        misses++;
        if (now.size() >= MOST) {
            before = now;
            now = new HashMap<>();
        }
        s = game.get();
        now.put(key, s);
        return s;
    }

    private static void check(FormattedCharSequence kept, FormattedCharSequence fresh) {
        checked++;
        List<Object> a = new ArrayList<>(), b = new ArrayList<>();
        kept.accept((i, style, c) -> a.add(i) && a.add(c) && a.add(style));
        fresh.accept((i, style, c) -> b.add(i) && b.add(c) && b.add(style));
        if (!a.equals(b)) Guard.disable(Feature.TEXT_LAYOUT, "a kept order of characters differs from the game's");
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Order of names: %d kept, %d worked out, %d compared with the game's", hits, misses, checked);
    }
}
