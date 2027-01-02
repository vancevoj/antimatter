package rip.antimatter.bench;

import rip.antimatter.early.Old;

import rip.antimatter.early.Glow;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/** Draws what {@link Glow} draws into a picture in memory, without the graphics card and without a window: the same look in any size. */
final class Picture implements Glow.Canvas {
    /** A PNG that was read. */
    static final class Image {
        private final int w;
        private final int h;
        private final int[] argb;

        public Image(int w, int h, int[] argb) {
            this.w = w;
            this.h = h;
            this.argb = argb;
        }

        public int w() { return w; }
        public int h() { return h; }
        public int[] argb() { return argb; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Image)) return false;
            Image that = (Image) value;
            return this.w == that.w
                    && this.h == that.h
                    && java.util.Objects.equals(this.argb, that.argb);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.w, this.h, this.argb);
        }

        static Image read(InputStream in) throws IOException {
            java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(in);
            if (image == null) throw new IOException("no picture");
            int w = image.getWidth(), h = image.getHeight();
            return new Image(w, h, image.getRGB(0, 0, w, h, null, 0, w));
        }
    }

    private static void bytes(ByteArrayOutputStream out, byte[] data) { out.write(data, 0, data.length); }

    private final int w, h;
    private final float unit;
    private final float[] red, green, blue;
    private final Image font;
    private final int[] widths = new int[256];
    /** One letter of the sheet, in its pixels. */
    private final int cell;

    /**
     * @param unit pixels for one interface unit
     * @param font the game's sheet of letters, 16 by 16
     */
    Picture(int w, int h, float unit, Image font) {
        this.w = w;
        this.h = h;
        this.unit = unit;
        this.font = font;
        cell = font.w / 16;
        red = new float[w * h];
        green = new float[w * h];
        blue = new float[w * h];
        for (int i = 0; i < 256; i++) widths[i] = width(i);
    }

    private int width(int c) {
        if (c == ' ') return 4;
        for (int x = cell - 1; x >= 0; x--) for (int y = 0; y < cell; y++) if (font.argb[(c / 16 * cell + y) * font.w + c % 16 * cell + x] >>> 24 != 0) return (x + 1) * 8 / cell + 1;
        return 1;
    }

    private void blend(int at, float a, float r, float g, float b) {
        red[at] += (r - red[at]) * a;
        green[at] += (g - green[at]) * a;
        blue[at] += (b - blue[at]) * a;
    }

    private static float mix(int tl, int tr, int bl, int br, int shift, float u, float v) {
        float a = tl >>> shift & 255, b = tr >>> shift & 255, c = bl >>> shift & 255, d = br >>> shift & 255;
        return ((a + (b - a) * u) * (1 - v) + (c + (d - c) * u) * v) / 255;
    }

    @Override
    public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
        x0 *= unit;
        y0 *= unit;
        x1 *= unit;
        y1 *= unit;
        if (x1 <= x0 || y1 <= y0) return;
        for (int y = Math.max(0, (int) Math.floor(y0)); y < Math.min(h, Math.ceil(y1)); y++) {
            float cy = Math.min(y + 1, y1) - Math.max(y, y0), v = Old.clamp((y + .5f - y0) / (y1 - y0), 0, 1);
            for (int x = Math.max(0, (int) Math.floor(x0)); x < Math.min(w, Math.ceil(x1)); x++) {
                float cx = Math.min(x + 1, x1) - Math.max(x, x0), u = Old.clamp((x + .5f - x0) / (x1 - x0), 0, 1);
                float a = mix(tl, tr, bl, br, 24, u, v) * cx * cy;
                if (a > 0) blend(y * w + x, a, mix(tl, tr, bl, br, 16, u, v), mix(tl, tr, bl, br, 8, u, v), mix(tl, tr, bl, br, 0, u, v));
            }
        }
    }

    @Override
    public void text(String s, float x, float y, float scale, int argb) {
        float a = (argb >>> 24) / 255f, r = (argb >> 16 & 255) / 255f, g = (argb >> 8 & 255) / 255f, b = (argb & 255) / 255f, step = scale * unit * 8 / cell;
        float at = x * unit, top = y * unit;
        for (int i = 0; i < s.length(); i++) {
            int c = letter(s.charAt(i));
            if (c != ' ') {
                for (int v = 0; v < cell; v++) {
                    for (int u = 0; u < cell; u++) {
                        if (font.argb[(c / 16 * cell + v) * font.w + c % 16 * cell + u] >>> 24 == 0) continue;
                        fill(at + u * step, top + v * step, at + (u + 1) * step, top + (v + 1) * step, a, r, g, b);
                    }
                }
            }
            at += widths[c] * scale * unit;
        }
    }

    private void fill(float x0, float y0, float x1, float y1, float a, float r, float g, float b) {
        for (int y = Math.max(0, (int) Math.floor(y0)); y < Math.min(h, Math.ceil(y1)); y++) {
            float cy = Math.min(y + 1, y1) - Math.max(y, y0);
            for (int x = Math.max(0, (int) Math.floor(x0)); x < Math.min(w, Math.ceil(x1)); x++) blend(y * w + x, a * cy * (Math.min(x + 1, x1) - Math.max(x, x0)), r, g, b);
        }
    }

    private static int letter(char c) {
        return c >= 32 && c < 127 ? c : '?';
    }

    /** A picture, {@code size} units wide: every pixel here is the mean of what lies under it there, so that a small one keeps its colors. */
    void image(Image p, float x, float y, float size) {
        float left = x * unit, top = y * unit, wide = size * unit, high = wide * p.h / p.w;
        for (int v = Math.max(0, (int) Math.floor(top)); v < Math.min(h, Math.ceil(top + high)); v++) {
            float y0 = (Math.max(v, top) - top) / high * p.h, y1 = (Math.min(v + 1, top + high) - top) / high * p.h;
            for (int u = Math.max(0, (int) Math.floor(left)); u < Math.min(w, Math.ceil(left + wide)); u++) {
                float x0 = (Math.max(u, left) - left) / wide * p.w, x1 = (Math.min(u + 1, left + wide) - left) / wide * p.w;
                float a = 0, r = 0, g = 0, b = 0;
                for (int sy = (int) y0; sy < Math.min(p.h, Math.ceil(y1)); sy++) {
                    float part = Math.min(sy + 1, y1) - Math.max(sy, y0);
                    for (int sx = (int) x0; sx < Math.min(p.w, Math.ceil(x1)); sx++) {
                        int c = p.argb[sy * p.w + sx];
                        float weight = part * (Math.min(sx + 1, x1) - Math.max(sx, x0)) * (c >>> 24) / 255f;
                        a += weight;
                        r += weight * (c >> 16 & 255) / 255f;
                        g += weight * (c >> 8 & 255) / 255f;
                        b += weight * (c & 255) / 255f;
                    }
                }
                if (a > 0) blend(v * w + u, Math.min(1, a / (p.w * p.h) * wide * high), r / a, g / a, b / a);
            }
        }
    }

    @Override
    public int width(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) n += widths[letter(s.charAt(i))];
        return n;
    }

    @Override
    public float pixel() {
        return 1 / unit;
    }

    byte[] png() {
        byte[] raw = new byte[h * (1 + w * 3)];
        int n = 0;
        for (int y = 0; y < h; y++) {
            raw[n++] = 0;
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                // half a step of noise in a fixed pattern: soft light would show rings otherwise
                float d = ((x * 5 + y * 3 & 7) - 3.5f) / 16;
                raw[n++] = level(red[i], d);
                raw[n++] = level(green[i], d);
                raw[n++] = level(blue[i], d);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length / 8);
        bytes(out, new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        chunk(out, "IHDR", ByteBuffer.allocate(13).putInt(w).putInt(h).put((byte) 8).put((byte) 2).put((byte) 0).put((byte) 0).put((byte) 0).array());
        Deflater z = new Deflater(Deflater.DEFAULT_COMPRESSION);
        try {
            z.setInput(raw);
            z.finish();
            ByteArrayOutputStream data = new ByteArrayOutputStream(raw.length / 8);
            byte[] part = new byte[1 << 16];
            while (!z.finished()) data.write(part, 0, z.deflate(part));
            chunk(out, "IDAT", data.toByteArray());
        } finally {
            z.end();
        }
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static byte level(float v, float d) {
        return (byte) Old.clamp(Math.round(v * 255 + d), 0, 255);
    }

    private static void chunk(ByteArrayOutputStream out, String kind, byte[] data) {
        byte[] name = kind.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        bytes(out, ByteBuffer.allocate(4).putInt(data.length).array());
        bytes(out, name);
        bytes(out, data);
        bytes(out, ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }
}
