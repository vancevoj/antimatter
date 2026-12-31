package ee.vance.antimatter.fx;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Name text visual order ({@code text.visualOrder}, T0). Name tags are drawn from a component that is built anew every
 * frame ({@code getDisplayName}), so its visual order (bidirectional reordering: the text and per-character styles
 * gathered, an ICU {@code Bidi} run, Arabic shaping per run, a composite sequence) is computed again every frame.
 * The result depends only on the pieces the component visits (style and text, in order) and the language, so it is
 * kept per pieces: an equal name gets the same sequence object, which also lets the text layout cache keep its
 * layout. Only for vanilla's {@code MutableComponent} (or the lazy name wrapping one) and vanilla's client language.
 */
public final class VisualOrder {
    public static long hits;
    public static long misses;
    private static int ready;
    private static final int MAX = 1024;
    private static final LinkedHashMap<Key, FormattedCharSequence> CACHE = new LinkedHashMap<>(256, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, FormattedCharSequence> e) {
            return size() > MAX;
        }
    };

    /** A fresh visitor per lookup keeps nested component visits independent. Freeze it before hashing. */
    static final class Key implements FormattedText.StyledContentConsumer<Void> {
        private final Language language;
        private final int hash;
        private Object[] pieces = new Object[2];
        private int used;
        private boolean frozen;

        Key(Language language, FormattedText text) {
            this.language = language;
            text.visit(this, Style.EMPTY);
            frozen = true; // A retained visitor must never mutate a cache entry.
            // Match Arrays.hashCode for the populated range, without allocating a trimmed copy on hits.
            int h = 1;
            for (int i = 0; i < used; i++) h = 31 * h + Objects.hashCode(pieces[i]);
            hash = 31 * System.identityHashCode(language) + h;
        }

        void compact() {
            if (used != pieces.length) pieces = Arrays.copyOf(pieces, used);
        }

        @Override
        public Optional<Void> accept(Style style, String text) {
            if (!frozen) {
                if (used == pieces.length) pieces = Arrays.copyOf(pieces, used * 2);
                pieces[used++] = style;
                pieces[used++] = text;
            }
            return Optional.empty();
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && k.hash == hash && k.language == language
                    && Arrays.equals(k.pieces, 0, k.used, pieces, 0, used);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private VisualOrder() {
    }

    /** Keep the wrapped operation for the original component, including foreign hooks. */
    public static FormattedCharSequence ofOperation(Component text, Operation<FormattedCharSequence> original) {
        if (!Feature.TEXT_LAYOUT.on() || !RenderSystem.isOnRenderThread() || (ready <= 0 && !ready())) {
            return original.call(text);
        }
        Language lang = Language.getInstance();
        Component real = text instanceof ee.vance.antimatter.entity.LazyComponent lazy ? lazy.real() : text;
        if (lang.getClass() != ClientLanguage.class || real.getClass() != MutableComponent.class
                || ((ee.vance.antimatter.mixin.textorder.MutableComponentOrderAccess) real).antimatter$decomposedWith() == lang) {
            return original.call(text); // a component drawn again holds its own order already
        }
        Key key = new Key(lang, real);
        FormattedCharSequence seq = CACHE.get(key);
        if (seq != null) {
            hits++;
            if (checksLeft > 0) {
                check(seq, original.call(text));
            }
            return seq;
        }
        misses++;
        seq = original.call(text);
        key.compact();
        CACHE.put(key, seq);
        return seq;
    }

    private static int checksLeft = 256;
    public static long verified;
    public static long mismatches;

    /** Kept against fresh: the same code points with equal styles at the same indices. */
    private static void check(FormattedCharSequence kept, FormattedCharSequence fresh) {
        checksLeft--;
        verified++;
        List<Object> a = new ArrayList<>();
        List<Object> b = new ArrayList<>();
        kept.accept((i, style, cp) -> a.add(i + ":" + cp) && a.add(style));
        fresh.accept((i, style, cp) -> b.add(i + ":" + cp) && b.add(style));
        if (!a.equals(b)) {
            mismatches++;
            Guard.disable(Feature.TEXT_LAYOUT, "a kept visual order differs from vanilla's");
        } else if (checksLeft == 0) {
            Log.info("Name text visual order: first 256 kept orders matched vanilla");
        }
    }

    private static synchronized boolean ready() {
        if (ready != 0) {
            return ready > 0;
        }
        String own = Foreign.touchingAny(Set.of("getVisualOrder"), "net.minecraft.client.resources.language.ClientLanguage");
        if (own == null) {
            own = Foreign.touchingAny(Set.of(), "net.minecraft.client.resources.language.FormattedBidiReorder", "net.minecraft.network.chat.SubStringSource");
        }
        if (own == null) {
            own = Foreign.touchingAny(Set.of("getVisualOrderText", "visit"), "net.minecraft.network.chat.MutableComponent");
        }
        if (own != null) {
            ready = -1;
            Guard.disable(Feature.TEXT_LAYOUT, "another mod changes text ordering (" + own + ")");
            return false;
        }
        ready = 1;
        return true;
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "name text visual order %s: %d kept, %d computed, %d checked against vanilla, %d differed",
                Feature.TEXT_LAYOUT.on() ? "on" : "off", hits, misses, verified, mismatches);
    }
}
