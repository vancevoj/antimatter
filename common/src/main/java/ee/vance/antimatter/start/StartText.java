package ee.vance.antimatter.start;

import com.ibm.icu.text.ArabicShaping;
import com.ibm.icu.text.Bidi;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** The game's font for the few texts of the title screen: letters come out where and how the game puts them. */
final class StartText {
    /** One letter: its picture, where it lies (in units of the interface, from the pen), how far the pen moves on and how far its shadow falls. */
    record Letter(StartAtlas.Image picture, float left, float top, float right, float bottom, float advance, float shadow, float u0, float v0, float u1, float v1) {
    }

    private interface Source {
        Letter letter(int c) throws IOException;
    }

    private final StartFiles files;
    private final StartAtlas atlas;
    private final List<Source> sources = new ArrayList<>();
    private final Map<Integer, Letter> letters = new HashMap<>();
    private final boolean uniform, japanese, rightToLeft;

    /** @throws IOException when the player's font has a kind of letter this class cannot make */
    StartText(StartFiles files, StartAtlas atlas, boolean uniform, boolean japanese, boolean rightToLeft) throws IOException {
        this.files = files;
        this.atlas = atlas;
        this.uniform = uniform;
        this.japanese = japanese;
        this.rightToLeft = rightToLeft;
        read("minecraft:default", 0);
        if (sources.isEmpty()) throw new IOException("no font");
    }

    private static String file(String id, String folder, String end) {
        int i = id.indexOf(':');
        return (i < 0 ? "minecraft" : id.substring(0, i)) + "/" + folder + id.substring(i + 1) + end;
    }

    private void read(String font, int depth) throws IOException {
        if (depth > 8) throw new IOException("fonts refer to each other");
        String text = files.text(file(font, "font/", ".json"));
        if (text == null || !(StartJson.at(StartJson.parse(text), "providers") instanceof List<?> providers)) throw new IOException("font " + font + " is missing");
        for (Object p : providers) {
            if (Boolean.TRUE.equals(StartJson.at(p, "filter", "uniform")) != uniform && StartJson.at(p, "filter", "uniform") != null) continue;
            if (Boolean.TRUE.equals(StartJson.at(p, "filter", "jp")) != japanese && StartJson.at(p, "filter", "jp") != null) continue;
            switch (String.valueOf(StartJson.at(p, "type"))) {
                case "reference" -> read(String.valueOf(StartJson.at(p, "id")), depth + 1);
                case "space" -> space(p);
                case "bitmap" -> bitmap(p);
                case "unihex" -> sources.add(new Hex(String.valueOf(StartJson.at(p, "hex_file")), StartJson.at(p, "size_overrides")));
                default -> throw new IOException("font with letters of the kind " + StartJson.at(p, "type"));
            }
        }
    }

    private void space(Object p) {
        Map<Integer, Letter> m = new HashMap<>();
        if (StartJson.at(p, "advances") instanceof Map<?, ?> a) a.forEach((k, v) -> m.put(((String) k).codePointAt(0), new Letter(null, 0, 0, 0, 0, ((Double) v).floatValue(), 1, 0, 0, 0, 0)));
        sources.add(m::get);
    }

    private void bitmap(Object p) throws IOException {
        String name = String.valueOf(StartJson.at(p, "file"));
        int height = StartJson.number(StartJson.at(p, "height"), 8), ascent = StartJson.number(StartJson.at(p, "ascent"), 7);
        if (!(StartJson.at(p, "chars") instanceof List<?> rows)) return;
        Map<Integer, int[]> places = new HashMap<>();
        int columns = 0;
        for (int y = 0; y < rows.size(); y++) {
            int[] line = ((String) rows.get(y)).codePoints().toArray();
            columns = line.length;
            for (int x = 0; x < line.length; x++) if (line[x] != 0) places.put(line[x], new int[]{x, y});
        }
        int cols = columns;
        StartAtlas.Image[] picture = new StartAtlas.Image[1];   // read when the first letter is needed
        sources.add(c -> {
            int[] at = places.get(c);
            if (at == null) return null;
            if (picture[0] == null) {
                byte[] b = files.asset(file(name, "textures/", ""));
                if (b == null) throw new IOException("letters " + name + " are missing");
                picture[0] = atlas.decode(b);
            }
            StartAtlas.Image i = picture[0];
            int w = i.width() / cols, h = i.height() / rows.size(), wide = w;
            float scale = (float) height / h;
            for (; wide > 0; wide--) {
                boolean any = false;
                for (int y = 0; y < h && !any; y++) any = i.solid(at[0] * w + wide - 1, at[1] * h + y);
                if (any) break;
            }
            float top = 7 - ascent;
            return new Letter(i, 0, top, w * scale, top + h * scale, (int) (0.5 + wide * scale) + 1, 1, at[0] * w, at[1] * h, (at[0] + 1) * w, (at[1] + 1) * h);
        });
    }

    /** GNU Unifont, a letter a line in a zip: only the lines of the letters that are needed are kept. */
    private final class Hex implements Source {
        private final String file;
        private final List<int[]> sizes = new ArrayList<>();
        private Map<Integer, String> lines;

        Hex(String file, Object overrides) {
            this.file = file;
            if (overrides instanceof List<?> l) for (Object o : l) sizes.add(new int[]{String.valueOf(StartJson.at(o, "from")).codePointAt(0), String.valueOf(StartJson.at(o, "to")).codePointAt(0),
                    StartJson.number(StartJson.at(o, "left"), 0), StartJson.number(StartJson.at(o, "right"), 15)});
        }

        private void load() throws IOException {
            lines = new HashMap<>();
            byte[] zip = files.asset(file(file, "", ""));
            if (zip == null) return;
            try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
                for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                    if (!e.getName().endsWith(".hex")) continue;
                    byte[] b = in.readAllBytes();
                    for (int i = 0; i < b.length; ) {
                        int code = 0, end = i;
                        for (; b[i] != ':'; i++) code = code << 4 | Character.digit(b[i], 16);
                        for (end = ++i; end < b.length && b[end] != '\n'; end++) ;
                        if (wanted.contains(code)) lines.put(code, new String(b, i, end - i, java.nio.charset.StandardCharsets.ISO_8859_1).trim());
                        i = end + 1;
                    }
                }
            }
        }

        @Override
        public Letter letter(int c) throws IOException {
            if (lines == null) load();
            String l = lines.get(c);
            if (l == null) return null;
            int digits = l.length() / 16, bits = digits * 4;
            int[] rows = new int[16];
            int all = 0;
            for (int y = 0; y < 16; y++) all |= rows[y] = Integer.parseUnsignedInt(l.substring(y * digits, (y + 1) * digits), 16) << 32 - bits;
            int left = all == 0 ? 0 : Integer.numberOfLeadingZeros(all), right = all == 0 ? bits : 31 - Integer.numberOfTrailingZeros(all);
            for (int[] s : sizes) if (c >= s[0] && c <= s[1]) {
                left = s[2];
                right = s[3];
                break;
            }
            int w = right - left + 1;
            int[] px = new int[w * 16];
            for (int y = 0; y < 16; y++) for (int x = 0; x < w; x++) if (left + x < 32 && (rows[y] << left + x) < 0) px[y * w + x] = -1;
            return new Letter(atlas.picture(w, 16, px), 0, 0, w / 2f, 8, w / 2 + 1, 0.5f, 0, 0, w, 16);
        }
    }

    private final java.util.Set<Integer> wanted = new java.util.HashSet<>();

    /** Names the letters that will be asked for, so the big font files are gone through once. */
    void need(String... texts) {
        for (String t : texts) if (t != null) order(t).codePoints().forEach(wanted::add);
    }

    private Letter letter(int c) throws IOException {
        Letter l = letters.get(c);
        if (l != null) return l;
        for (Source s : sources) if ((l = s.letter(c)) != null) {
            letters.put(c, l);
            return l;
        }
        throw new IOException("no picture for the letter " + Integer.toHexString(c));
    }

    /** The letters from left to right, as the game orders and joins them. */
    private String order(String t) {
        boolean plain = !rightToLeft;
        for (int i = 0; i < t.length() && plain; i++) plain = t.charAt(i) < 0x590;
        if (plain) return t;
        try {
            Bidi b = new Bidi(new ArabicShaping(ArabicShaping.LETTERS_SHAPE).shape(t), rightToLeft ? Bidi.LEVEL_DEFAULT_RTL : Bidi.LEVEL_DEFAULT_LTR);
            b.setReorderingMode(Bidi.REORDER_DEFAULT);
            return b.writeReordered(Bidi.DO_MIRRORING);
        } catch (Exception e) {
            return t;
        }
    }

    int width(String t) throws IOException {
        float w = 0;
        for (int c : order(t).codePoints().toArray()) w += letter(c).advance;
        return (int) Math.ceil(w);
    }

    /** Writes t with its shadow into q. The matrix (a b c d e f) places it, null: x and y are enough. */
    void write(StartQuads q, String t, float x, float y, int color, float[] place) throws IOException {
        int shade = color & 0xFF000000 | (color >> 16 & 255) / 4 << 16 | (color >> 8 & 255) / 4 << 8 | (color & 255) / 4;
        for (int c : order(t).codePoints().toArray()) {
            Letter l = letter(c);
            if (l.picture != null) {
                q.quad(l.picture, x + l.left + l.shadow, y + l.top + l.shadow, x + l.right + l.shadow, y + l.bottom + l.shadow, l.u0, l.v0, l.u1, l.v1, shade, place);
                q.quad(l.picture, x + l.left, y + l.top, x + l.right, y + l.bottom, l.u0, l.v0, l.u1, l.v1, color, place);
            }
            x += l.advance;
        }
    }

    /** A line under a text, as the game underlines. */
    void line(StartQuads q, StartAtlas.Image white, float x0, float x1, float y, int color) {
        int shade = color & 0xFF000000 | (color >> 16 & 255) / 4 << 16 | (color >> 8 & 255) / 4 << 8 | (color & 255) / 4;
        q.quad(white, x0 - 1 + 1, y + 8 + 1, x1 + 1, y + 9 + 1, 0, 0, 1, 1, shade, null);
        q.quad(white, x0 - 1, y + 8, x1, y + 9, 0, 0, 1, 1, color, null);
    }
}
