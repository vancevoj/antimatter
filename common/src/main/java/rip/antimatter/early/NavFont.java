package rip.antimatter.early;

/** Use the current Minecraft font as soon as it exists. During startup read the width of each cell from ASCII. */
final class NavFont {
    final VanillaTitle title;
    final int[] widths = new int[256];

    private NavFont(VanillaTitle title) {
        this.title = title;
        VanillaTitle.Img font = title.image("textures/font/ascii.png");
        if (font == null) {
            java.util.Arrays.fill(widths, 6);
        } else {
            int cw = font.width / 16, ch = font.height / 16;
            for (int n = 0; n < 256; n++) {
                int used = 0;
                for (int y = 0; y < ch; y++) {
                    int first = ((n / 16) * ch + y) * font.width + n % 16 * cw;
                    for (int i = cw - 1; i >= used; i--) {
                        if ((font.pixels[first + i] >>> 24) != 0) {
                            used = i + 1;
                            break;
                        }
                    }
                }
                widths[n] = Math.round(8f * used / cw) + 1;
            }
        }
        widths[32] = 4;
    }

    static NavFont load(VanillaTitle title) { return new NavFont(title); }

    float advance(int c) {
        if (title.live) return GameFont.width(new String(Character.toChars(c)));
        return widths[c > 0 && c < 256 ? c : '?'];
    }

    int width(String s) {
        if (title.live) return GameFont.width(s);
        int n = 0;
        for (int i = 0; i < s.length(); i++) n += (int) advance(s.charAt(i));
        return n;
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
