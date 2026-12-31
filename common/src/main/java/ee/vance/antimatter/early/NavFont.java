package ee.vance.antimatter.early;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * The game's default font for the early menus, read from its own files: the bitmap providers of
 * {@code font/include/default.json} (accented, non-Latin European, ASCII) and the space provider, glyph widths measured
 * the way the game's bitmap provider does (rightmost column with any alpha, scaled, plus one). Characters only the
 * unifont fallback has are drawn as '?'.
 */
final class NavFont {
    /** One glyph: its sheet, cell in texels, the drawn size and offset in GUI pixels, and its advance. */
    record Glyph(String sheet, int u, int v, int cw, int ch, float scale, int ascent, int height, float advance, boolean empty) {
    }

    private final Map<Integer, Glyph> glyphs = new HashMap<>();
    private final Map<Integer, Float> spaces = new HashMap<>();
    private Glyph unknown;

    private NavFont() {
    }

    static NavFont load(VanillaTitle t) {
        NavFont f = new NavFont();
        f.spaces.put((int) ' ', 4f);
        try {
            byte[] sp = t.raw("assets/minecraft/font/include/space.json");
            if (sp != null) {
                JsonObject o = JsonParser.parseString(new String(sp, StandardCharsets.UTF_8)).getAsJsonObject();
                for (JsonElement p : o.getAsJsonArray("providers")) {
                    JsonObject po = p.getAsJsonObject();
                    if ("space".equals(po.get("type").getAsString())) {
                        for (var e : po.getAsJsonObject("advances").entrySet()) {
                            f.spaces.put(e.getKey().codePointAt(0), e.getValue().getAsFloat());
                        }
                    }
                }
            }
            byte[] d = t.raw("assets/minecraft/font/include/default.json");
            if (d != null) {
                JsonObject o = JsonParser.parseString(new String(d, StandardCharsets.UTF_8)).getAsJsonObject();
                for (JsonElement p : o.getAsJsonArray("providers")) {
                    JsonObject po = p.getAsJsonObject();
                    if (!"bitmap".equals(po.get("type").getAsString())) {
                        continue;
                    }
                    String file = po.get("file").getAsString();
                    String key = "textures/" + (file.contains(":") ? file.substring(file.indexOf(':') + 1) : file);
                    VanillaTitle.Img img = t.image(key);
                    if (img == null) {
                        continue;
                    }
                    int height = po.has("height") ? po.get("height").getAsInt() : 8;
                    int ascent = po.get("ascent").getAsInt();
                    JsonArray rows = po.getAsJsonArray("chars");
                    int cols = rows.get(0).getAsString().codePointCount(0, rows.get(0).getAsString().length());
                    int cw = img.w() / cols, ch = img.h() / rows.size();
                    float scale = (float) height / ch;
                    for (int r = 0; r < rows.size(); r++) {
                        String row = rows.get(r).getAsString();
                        int c = 0;
                        for (int i = 0; i < row.length(); ) {
                            int cp = row.codePointAt(i);
                            i += Character.charCount(cp);
                            if (cp != 0 && !f.glyphs.containsKey(cp) && !f.spaces.containsKey(cp)) {
                                int u = c * cw, v = r * ch;
                                int w = actualWidth(img, u, v, cw, ch);
                                f.glyphs.put(cp, new Glyph(key, u, v, cw, ch, scale, ascent, height, (int) (0.5 + w * scale) + 1, w == 0));
                            }
                            c++;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // the ASCII sheet below at least
        }
        f.unknown = f.glyphs.get((int) '?');
        return f;
    }

    private static int actualWidth(VanillaTitle.Img img, int u, int v, int cw, int ch) {
        for (int x = cw - 1; x >= 0; x--) {
            for (int y = 0; y < ch; y++) {
                if ((img.rgba()[((v + y) * img.w() + u + x) * 4 + 3] & 0xFF) != 0) {
                    return x + 1;
                }
            }
        }
        return 0;
    }

    Glyph glyph(int cp) {
        Glyph g = glyphs.get(cp);
        return g != null ? g : spaces.containsKey(cp) || Character.isSpaceChar(cp) ? null : unknown;
    }

    float advance(int cp) {
        Float s = spaces.get(cp);
        if (s != null) {
            return s;
        }
        if (!glyphs.containsKey(cp) && Character.isSpaceChar(cp)) {
            return 4; // narrow and no-break spaces (the date format has them): a space
        }
        Glyph g = glyph(cp);
        return g == null ? 0 : g.advance();
    }

    int width(String s) {
        float w = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            w += advance(cp);
        }
        return (int) Math.ceil(w);
    }

    /** The longest prefix of {@code s} that fits in {@code max} pixels. */
    String clip(String s, int max) {
        float w = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            float a = advance(cp);
            if (w + a > max) {
                return s.substring(0, i);
            }
            w += a;
            i += Character.charCount(cp);
        }
        return s;
    }

    /** Splits text into lines of at most {@code max} pixels at spaces (the game's word wrap, simplified). */
    java.util.List<String> split(String s, int max) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String para : s.split("\n", -1)) {
            StringBuilder line = new StringBuilder();
            for (String word : para.split(" ", -1)) {
                String next = line.length() == 0 ? word : line + " " + word;
                if (width(next) <= max || line.length() == 0) {
                    line.setLength(0);
                    line.append(next);
                } else {
                    out.add(line.toString());
                    line.setLength(0);
                    line.append(word);
                }
            }
            out.add(line.toString());
        }
        return out;
    }
}
