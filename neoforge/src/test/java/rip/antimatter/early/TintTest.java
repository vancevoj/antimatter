package rip.antimatter.early;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TintTest {
    @AfterEach
    void white() {
        Tint.set(Tint.WHITE);
    }

    @Test
    void codes() {
        assertEquals(0xFF8800, Tint.of("#ff8800"));
        assertEquals(0xFF8800, Tint.of(" FF8800 "));
        assertEquals(0xFF8800, Tint.of("#f80"));
        assertEquals(0xFF8800, Tint.of("0xFF8800"));
        for (String s : new String[]{null, "", "#", "ff88", "ff8800ff", "gg8800", "red", "-12345", "\uFF11\uFF12\uFF13"}) assertEquals(-1, Tint.of(s), s);
        Tint.saved("nonsense");
        assertEquals(Tint.WHITE, Tint.get());
    }

    @Test
    void whiteChangesNothing() {
        for (int c : new int[]{0xFFF7F9FF, 0x40FFFFFF, 0xE6050507, 0xFF4D94FF}) {
            assertEquals(c, Tint.light(c));
            assertEquals(c, Tint.words(c));
        }
    }

    @Test
    void greysTakeTheColorAndColorsStay() {
        Tint.set(0x4D94FF);
        assertEquals(0x804D94FF, Tint.light(0x80FFFFFF));
        assertEquals(0xFF26497F, Tint.light(0xFF7F7F7F));
        assertEquals(0xFF000000, Tint.light(0xFF000000));
        assertEquals(0xFFFF5A5A, Tint.light(0xFFFF5A5A));
    }

    /** Whatever somebody chooses, black too: words can be read on black and edges can be seen. */
    @Test
    void everythingCanBeRead() {
        for (int c : new int[]{0, 0x0000FF, 0x200000, 0x101010, 0x7F0000, 0xFF0000, 0x00FF00}) {
            Tint.set(c);
            assertEquals(c, Tint.get());
            assertTrue(contrast(Tint.words(-1)) >= 7, Tint.name(c));
            assertTrue(contrast(Tint.light(-1)) >= 2.3, Tint.name(c));
        }
    }

    private static double contrast(int c) {
        double y = 0;
        double[] k = {.2126, .7152, .0722};
        for (int i = 0; i < 3; i++) {
            double v = (c >> 16 - 8 * i & 255) / 255.0;
            y += k[i] * (v <= .04045 ? v / 12.92 : Math.pow((v + .055) / 1.055, 2.4));
        }
        return (y + .05) / .05;
    }

    private static final List<Integer> taken = new ArrayList<>();

    private static ColorRow row() {
        taken.clear();
        return new ColorRow(c -> {
            taken.add(c);
            Tint.set(c);
        });
    }

    private static void type(ColorRow r, String s) {
        for (char c : s.toCharArray()) r.type(c);
    }

    @Test
    void aClickOnAReadyColor() {
        ColorRow r = row();
        for (int i = 0; i < Tint.READY.length; i++) {
            float x = 72 + 17 * i + 5;
            assertEquals(i, ColorRow.at(x));
            assertFalse(ColorRow.inField(x, ColorRow.WIDTH));
            assertTrue(r.click(x, ColorRow.WIDTH));
            assertEquals(Tint.READY[i], Tint.get());
        }
        assertFalse(r.click(20, ColorRow.WIDTH));
    }

    @Test
    void typing() {
        ColorRow r = row();
        r.click(300, ColorRow.WIDTH);
        assertTrue(r.typing());
        assertEquals("FFFFFF", r.shown());
        type(r, "#ff88zz");   // the first digit takes the place of what stood there, other letters do nothing
        assertEquals("FF88", r.shown());
        assertEquals(List.of(), taken);
        type(r, "00");
        assertEquals(List.of(0xFF8800), taken);   // without Enter
        r.key(259);
        type(r, "1");
        assertEquals(List.of(0xFF8800, 0xFF8801), taken);
        r.key(257);
        assertFalse(r.typing());
        r.click(300, ColorRow.WIDTH);
        type(r, "0af");
        r.leave();   // three digits are enough then
        assertEquals(0x00AAFF, Tint.get());
        r.click(300, ColorRow.WIDTH);
        type(r, "12");
        r.leave();   // no color: as it was
        assertEquals(0x00AAFF, Tint.get());
        assertEquals("00AAFF", r.shown());
        assertTrue(r.paste(" #3FE0C5\n"));
        assertEquals(0x3FE0C5, Tint.get());
        assertEquals("#3FE0C5", r.copy());
    }

    @Test
    void arrowsGoThroughTheReadyOnes() {
        ColorRow r = row();
        r.key(262);
        assertEquals(Tint.READY[1], Tint.get());
        r.key(263);
        r.key(263);
        assertEquals(Tint.READY[Tint.READY.length - 1], Tint.get());
    }
}
