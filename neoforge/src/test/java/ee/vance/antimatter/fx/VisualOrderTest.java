package ee.vance.antimatter.fx;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class VisualOrderTest {
    @Test
    void preservesTheOriginalStyleAndTextHashAcrossArrayGrowthBoundaries() {
        Language language = Language.getInstance();
        for (int count = 0; count <= 65; count++) {
            FormattedText[] spans = new FormattedText[count];
            Object[] expected = new Object[count * 2];
            for (int i = 0; i < count; i++) {
                Style style = (i & 1) == 0 ? Style.EMPTY : Style.EMPTY.withBold(true);
                String text = i + " שלום \uD834\uDD1E";
                spans[i] = FormattedText.of(text, style);
                expected[2 * i] = style;
                expected[2 * i + 1] = text;
            }
            FormattedText line = FormattedText.composite(spans);
            VisualOrder.Key key = new VisualOrder.Key(language, line);
            assertEquals(31 * System.identityHashCode(language) + Arrays.hashCode(expected), key.hashCode());
            VisualOrder.Key cached = new VisualOrder.Key(language, line);
            cached.compact();
            assertEquals(key, cached);
            assertEquals(cached, key);
            assertEquals(key.hashCode(), cached.hashCode());
            assertNotEquals(key, new VisualOrder.Key(null, line));
        }
    }

    @Test
    void distinguishesHashCollisionsStylesOrderAndSegmentation() {
        VisualOrder.Key first = key(FormattedText.of("Aa"));
        VisualOrder.Key collision = key(FormattedText.of("BB"));
        assertEquals(first.hashCode(), collision.hashCode());
        assertNotEquals(first, collision);
        assertNotEquals(first, key(FormattedText.of("Aa", Style.EMPTY.withBold(true))));
        FormattedText a = FormattedText.of("A");
        FormattedText b = FormattedText.of("a");
        assertNotEquals(first, key(a, b));
        assertNotEquals(key(a, b), key(b, a));
    }

    @Test
    void retainedVisitorCannotChangeAFinishedKey() {
        VisualOrder.Key key = key(FormattedText.of("name"));
        key.accept(Style.EMPTY, "later");
        assertEquals(key(FormattedText.of("name")), key);
    }

    private static VisualOrder.Key key(FormattedText... spans) {
        return new VisualOrder.Key(Language.getInstance(), FormattedText.composite(spans));
    }
}
