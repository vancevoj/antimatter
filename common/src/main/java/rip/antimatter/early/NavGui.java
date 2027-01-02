package rip.antimatter.early;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the early menus draw, as rectangles in GUI pixels with their pictures. Nothing here knows a graphics card: the start
 * package's painter reads the finished list (runs, corners, pictures) and draws it with the game's own device.
 */
public final class NavGui {
    /** Rectangles that share a picture. cut: left, top, right, bottom in window pixels from the upper left corner, or null. */
    public record Run(String picture, int first, int count, int[] cut) {
    }

    /** Pixels as red, green, blue, alpha, top row first. smooth: sampled between its pixels. */
    public record Picture(int width, int height, byte[] rgba, boolean smooth) {
    }

    /** Bytes of one corner: place, place on the picture, colour. */
    public static final int CORNER = 20;
    private static final String WHITE = "antimatter:white";

    final VanillaTitle vt;
    final NavFont font;
    int fbW, fbH, scale = 1, guiW, guiH;
    private boolean video;

    private float[] places = new float[16 * 1024];
    private int[] colors = new int[4 * 1024];
    private int quads, first, behind;
    private String batch;
    private int[] cut;
    private final List<Run> runs = new ArrayList<>();
    private float spin;
    private int blur;
    /** Null: the picture is missing. */
    private final Map<String, Picture> pictures = new HashMap<>();

    private NavGui(VanillaTitle vt) {
        this.vt = vt;
        this.font = NavFont.load(vt);
        pictures.put(WHITE, new Picture(1, 1, new byte[]{-1, -1, -1, -1}, false));
    }

    static NavGui create(VanillaTitle vt) {
        return new NavGui(vt);
    }

    // ---- what the painter reads

    public List<Run> runs() {
        return runs;
    }

    /** So many of the first runs belong to the room behind the menu and are blurred with it. */
    public int behind() {
        return behind;
    }

    public int count() {
        return quads;
    }

    public int unit() {
        return scale;
    }

    /** Where the panorama looks, in degrees. */
    public float spin() {
        return spin;
    }

    /** The radius of the blur in pixels; 0: none. */
    public int blur() {
        return blur;
    }

    public Picture picture(String key) {
        if (!pictures.containsKey(key)) {
            VanillaTitle.Img i = vt.image(key);
            JsonObject m = i == null ? null : vt.meta(key);
            boolean smooth = m != null && m.has("texture") && m.getAsJsonObject("texture").has("blur") && m.getAsJsonObject("texture").get("blur").getAsBoolean();
            pictures.put(key, i == null ? null : new Picture(i.w(), i.h(), i.rgba(), smooth));
        }
        return pictures.get(key);
    }

    /** Two triangles a rectangle. */
    public void corners(ByteBuffer out) {
        out.order(ByteOrder.nativeOrder());
        boolean little = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
        for (int q = 0; q < quads; q++) for (int c : ORDER) {
            int n = (q * 4 + c) * 4, argb = colors[q * 4 + c], abgr = argb & 0xFF00FF00 | (argb & 255) << 16 | argb >> 16 & 255;
            out.putFloat(places[n]).putFloat(places[n + 1]).putFloat(places[n + 2]).putFloat(places[n + 3]).putInt(little ? abgr : Integer.reverseBytes(abgr));
        }
    }

    private static final int[] ORDER = {0, 1, 2, 2, 3, 0};

    // ---- frame

    /** fbo: only the game's older versions have one. */
    void begin(int fbo, int fbW, int fbH, int guiScale, boolean video) {
        this.video = video;
        this.fbW = fbW;
        this.fbH = fbH;
        scale = Math.max(1, guiScale);
        guiW = (int) Math.ceil((double) fbW / scale);
        guiH = (int) Math.ceil((double) fbH / scale);
        quads = first = behind = blur = 0;
        batch = null;
        cut = null;
        runs.clear();
    }

    void end() {
        flush();
    }

    void flush() {
        if (quads > first && batch != null) runs.add(new Run(batch, first, quads - first, cut));
        first = quads;
    }

    // ---- pictures

    /** The size of a picture as {anything, width, height}; null when it is missing. */
    int[] texture(String key) {
        Picture p = picture(key);
        return p == null ? null : new int[]{1, p.width, p.height};
    }

    /** A picture the caller decoded (world and server icons), under its own key. */
    void putTexture(String key, VanillaTitle.Img img) {
        pictures.put(key, img == null ? null : new Picture(img.w(), img.h(), img.rgba(), false));
    }

    boolean hasTexture(String key) {
        return pictures.containsKey(key);
    }

    // ---- rectangles

    private boolean use(String key) {
        if (picture(key) == null) return false;
        if (!key.equals(batch)) {
            flush();
            batch = key;
        }
        if ((quads + 1) * 4 > colors.length) {
            colors = Arrays.copyOf(colors, colors.length * 2);
            places = Arrays.copyOf(places, places.length * 2);
        }
        return true;
    }

    private void corner(int c, float x, float y, float u, float v, int argb) {
        int n = quads * 4 + c;
        places[n * 4] = x;
        places[n * 4 + 1] = y;
        places[n * 4 + 2] = u;
        places[n * 4 + 3] = v;
        colors[n] = argb;
    }

    /** The video screen is drawn in the look it has in the game ({@link Glow}); every other screen in Minecraft's own. */
    boolean glowing() {
        return video;
    }

    final Glow.Canvas light = new Glow.Canvas() {
        @Override
        public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
            use(WHITE);
            corner(0, x0, y0, 0, 0, Tint.light(tl));
            corner(1, x0, y1, 0, 1, Tint.light(bl));
            corner(2, x1, y1, 1, 1, Tint.light(br));
            corner(3, x1, y0, 1, 0, Tint.light(tr));
            quads++;
        }

        @Override
        public void text(String words, float x, float y, float scale, int argb) {
            String s = Say.t(words);
            if (argb >>> 24 >= 5) glyphs(s, x, y, scale, Tint.words(argb));
        }

        @Override
        public int width(String s) {
            return font.width(Say.t(s));
        }

        @Override
        public float pixel() {
            return 1f / scale;
        }
    };

    /** Part of a picture in shares of its size. */
    void blit(String key, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int argb) {
        if (!use(key)) return;
        corner(0, x0, y0, u0, v0, argb);
        corner(1, x0, y1, u0, v1, argb);
        corner(2, x1, y1, u1, v1, argb);
        corner(3, x1, y0, u1, v0, argb);
        quads++;
    }

    /** Pixels counted in a declared size of the picture; beyond it the picture repeats. */
    void blitTex(String key, int x, int y, float u, float v, int w, int h, int texW, int texH, int argb) {
        blit(key, x, y, x + w, y + h, u / texW, v / texH, (u + w) / texW, (v + h) / texH, argb);
    }

    void fill(int x0, int y0, int x1, int y1, int argb) {
        blit(WHITE, Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1), 0, 0, 1, 1, argb);
    }

    /** A sprite of the interface ("widget/button") as its description says: stretched, tiled or with fixed edges. */
    void sprite(String name, int x, int y, int w, int h) {
        sprite(name, x, y, w, h, 0xFFFFFFFF);
    }

    void sprite(String name, int x, int y, int w, int h, int argb) {
        String key = "textures/gui/sprites/" + name + ".png";
        if (w <= 0 || h <= 0 || picture(key) == null) return;
        JsonObject meta = vt.meta(key), s = meta != null && meta.has("gui") && meta.getAsJsonObject("gui").has("scaling") ? meta.getAsJsonObject("gui").getAsJsonObject("scaling") : null;
        String type = s == null ? "stretch" : s.get("type").getAsString();
        if (type.equals("stretch")) {
            blit(key, x, y, x + w, y + h, 0, 0, 1, 1, argb);
            return;
        }
        int sw = s.get("width").getAsInt(), sh = s.get("height").getAsInt();
        if (type.equals("tile")) {
            tiled(key, 0, 0, sw, sh, sw, sh, x, y, w, h, false, argb);
            return;
        }
        JsonElement b = s.get("border");
        boolean stretch = s.has("stretch_inner") && s.get("stretch_inner").getAsBoolean() || VideoTabs.continuousTrack(name);
        int left = Math.min(edge(b, "left"), w / 2), right = Math.min(edge(b, "right"), w / 2), top = Math.min(edge(b, "top"), h / 2), bottom = Math.min(edge(b, "bottom"), h / 2);
        if (w == sw) left = right = 0;
        if (h == sh) top = bottom = 0;
        int[] px = {0, left, w - right, w}, py = {0, top, h - bottom, h}, qx = {0, left, sw - right, sw}, qy = {0, top, sh - bottom, sh};
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++)
            tiled(key, qx[i], qy[j], qx[i + 1] - qx[i], qy[j + 1] - qy[j], sw, sh, x + px[i], y + py[j], px[i + 1] - px[i], py[j + 1] - py[j], stretch, argb);
    }

    private static int edge(JsonElement b, String side) {
        return b.isJsonPrimitive() ? b.getAsInt() : b.getAsJsonObject().get(side).getAsInt();
    }

    /** Covers a place with a part (in pixels of a picture of sw by sh): stretched, or again and again with the last one cut. */
    private void tiled(String key, int su, int sv, int tw, int th, int sw, int sh, int x, int y, int w, int h, boolean stretch, int argb) {
        if (w <= 0 || h <= 0 || tw <= 0 || th <= 0) return;
        float u = 1f / sw, v = 1f / sh;
        if (stretch) {
            blit(key, x, y, x + w, y + h, su * u, sv * v, (su + tw) * u, (sv + th) * v, argb);
            return;
        }
        for (int dx = 0; dx < w; dx += tw) for (int dy = 0; dy < h; dy += th) {
            int cw = Math.min(tw, w - dx), ch = Math.min(th, h - dy);
            blit(key, x + dx, y + dy, x + dx + cw, y + dy + ch, su * u, sv * v, (su + cw) * u, (sv + ch) * v, argb);
        }
    }

    // ---- text

    int width(String s) {
        return font.width(s);
    }

    /** Returns the x after the text. */
    float text(String s, float x, float y, int argb, boolean shadow) {
        if ((argb & 0xFC000000) == 0) argb |= 0xFF000000;
        if (shadow) glyphs(s, x + 1, y + 1, 1, argb & 0xFF000000 | (argb & 0xFCFCFC) >> 2);
        return glyphs(s, x, y, 1, argb);
    }

    void centered(String s, int cx, int y, int argb) {
        text(s, cx - font.width(s) / 2, y, argb, true);
    }

    private float glyphs(String s, float x, float y, float k, int argb) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            NavFont.Glyph g = font.glyph(cp);
            Picture p = g == null || g.empty() ? null : picture(g.sheet());
            if (p != null) {
                float top = y + (7 - g.ascent()) * k, w = g.cw() * g.scale() * k, h = g.height() * k;
                blit(g.sheet(), x, top, x + w, top + h, (float) g.u() / p.width, (float) g.v() / p.height, (float) (g.u() + g.cw()) / p.width, (float) (g.v() + g.ch()) / p.height, argb);
            }
            x += font.advance(cp) * k;
        }
        return x;
    }

    /** A label in the middle when it fits, else moving to and fro inside its box. */
    void scrollingText(String s, int minX, int minY, int maxX, int maxY, int argb) {
        scrollingText(s, (minX + maxX) / 2, minX, minY, maxX, maxY, argb);
    }

    void scrollingText(String s, int centerX, int minX, int minY, int maxX, int maxY, int argb) {
        int w = font.width(s), y = (minY + maxY - 9) / 2 + 1, over = w - (maxX - minX);
        if (over <= 0) {
            centered(s, Math.max(minX + w / 2, Math.min(centerX, maxX - w / 2)), y, argb);
            return;
        }
        double at = Math.sin(Math.PI / 2 * Math.cos(Math.PI * 2 * (System.nanoTime() / 1e9) / Math.max(over * 0.5, 3))) / 2 + 0.5;
        int[] outer = cut;
        scissor(minX, minY, maxX, maxY);
        if (outer != null) for (int i = 0; i < 4; i++) cut[i] = i < 2 ? Math.max(cut[i], outer[i]) : Math.min(cut[i], outer[i]);
        text(s, minX - (int) (at * over), y, argb, true);
        flush();
        cut = outer;
    }

    // ---- only what lies inside is drawn

    void scissor(int x0, int y0, int x1, int y1) {
        flush();
        cut = new int[]{Math.max(0, x0 * scale), Math.max(0, y0 * scale), Math.min(fbW, x1 * scale), Math.min(fbH, y1 * scale)};
    }

    void noScissor() {
        flush();
        cut = null;
    }

    // ---- behind the menu

    /** The panorama, blurred, under the game's dark menu picture. */
    void background(float yaw, int radius) {
        spin = yaw;
        blur = radius;
        blit("textures/gui/title/background/panorama_overlay.png", 0, 0, guiW, guiH, 0, 0, 1, 1, 0xFFFFFFFF);
        flush();
        behind = runs.size();
        blitTex("textures/gui/menu_background.png", 0, 0, 0, 0, guiW, guiH, 32, 32, 0xFFFFFFFF);
    }
}
