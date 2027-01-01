package ee.vance.antimatter.early;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

/**
 * Animated PNG (APNG) frames for the early FancyMenu title (Infinity's planet and button beam): each frame's chunks are
 * put back into a plain PNG, decoded like any image and composed on the canvas with the frame's blend and dispose
 * rules from the APNG specification. Frames come out as full canvas RGBA images with their delays.
 */
final class Apng {
    record Anim(int w, int h, List<byte[]> frames, int[] delayMs) {
        long bytes() {
            return (long) w * h * 4 * frames.size();
        }
    }

    private Apng() {
    }

    private record Chunk(String type, byte[] data) {
    }

    /** Null when the file is not an animated PNG (no acTL chunk before the image data) or cannot be read. */
    static Anim decode(byte[] png) {
        return decode(png, Integer.MAX_VALUE);
    }

    /** Only the first {@code maxFrames} frames (the first one alone is quick, for the first early frame). */
    static Anim decode(byte[] png, int maxFrames) {
        List<Chunk> chunks = chunks(png);
        if (chunks == null) {
            return null;
        }
        Chunk ihdr = null;
        boolean animated = false;
        List<Chunk> before = new ArrayList<>(); // PLTE, tRNS and friends: every frame needs them
        for (Chunk c : chunks) {
            if (c.type.equals("IHDR")) {
                ihdr = c;
            } else if (c.type.equals("acTL")) {
                animated = true;
            } else if (c.type.equals("IDAT") || c.type.equals("fcTL")) {
                break;
            } else if (!c.type.equals("IEND")) {
                before.add(c);
            }
        }
        if (ihdr == null || !animated) {
            return null;
        }
        ByteBuffer h = ByteBuffer.wrap(ihdr.data);
        int w = h.getInt(0), ht = h.getInt(4);
        List<int[]> ctl = new ArrayList<>();
        List<List<byte[]>> data = new ArrayList<>();
        for (Chunk c : chunks) {
            switch (c.type) {
                case "fcTL" -> {
                    ByteBuffer b = ByteBuffer.wrap(c.data);
                    ctl.add(new int[]{b.getInt(4), b.getInt(8), b.getInt(12), b.getInt(16), b.getShort(20) & 0xFFFF,
                            b.getShort(22) & 0xFFFF, c.data[24], c.data[25]});
                    data.add(new ArrayList<>());
                }
                case "IDAT" -> {
                    if (!data.isEmpty()) {
                        data.get(data.size() - 1).add(c.data);
                    }
                }
                case "fdAT" -> {
                    if (!data.isEmpty()) {
                        byte[] d = new byte[c.data.length - 4];
                        System.arraycopy(c.data, 4, d, 0, d.length);
                        data.get(data.size() - 1).add(d);
                    }
                }
                default -> {
                }
            }
        }
        if (ctl.isEmpty()) {
            return null;
        }
        byte[] canvas = new byte[w * ht * 4];
        List<byte[]> frames = new ArrayList<>();
        int[] delays = new int[Math.min(ctl.size(), Math.max(1, maxFrames))];
        int count = Math.min(ctl.size(), Math.max(1, maxFrames));
        for (int f = 0; f < count; f++) {
            int[] c = ctl.get(f);
            int fw = c[0], fh = c[1], fx = c[2], fy = c[3], dispose = c[6], blend = c[7];
            if (fw <= 0 || fh <= 0 || fx + fw > w || fy + fh > ht || data.get(f).isEmpty()) {
                return null;
            }
            byte[] ih = ihdr.data.clone();
            ByteBuffer.wrap(ih).putInt(0, fw).putInt(4, fh);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.writeBytes(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
            write(out, "IHDR", ih);
            for (Chunk b : before) {
                write(out, b.type, b.data);
            }
            for (byte[] d : data.get(f)) {
                write(out, "IDAT", d);
            }
            write(out, "IEND", new byte[0]);
            VanillaTitle.Img img = VanillaTitle.decodeImage(out.toByteArray());
            byte[] previous = dispose == 2 ? canvas.clone() : null;
            byte[] px = img.rgba();
            for (int y = 0; y < fh; y++) {
                for (int x = 0; x < fw; x++) {
                    int s = (y * fw + x) * 4, d = ((fy + y) * w + fx + x) * 4;
                    if (blend == 0) {
                        System.arraycopy(px, s, canvas, d, 4);
                    } else {
                        over(px, s, canvas, d);
                    }
                }
            }
            frames.add(canvas.clone());
            int num = c[4], den = c[5] == 0 ? 100 : c[5];
            int ms = num * 1000 / den;
            delays[f] = ms <= 10 ? 100 : ms; // like browsers: a delay of 10 ms or less plays at 100 ms
            if (dispose == 1) {
                for (int y = 0; y < fh; y++) {
                    java.util.Arrays.fill(canvas, ((fy + y) * w + fx) * 4, ((fy + y) * w + fx + fw) * 4, (byte) 0);
                }
            } else if (dispose == 2) {
                canvas = previous;
            }
        }
        return new Anim(w, ht, frames, delays);
    }

    /** Straight-alpha "over" (APNG blend_op 1). */
    private static void over(byte[] src, int s, byte[] dst, int d) {
        int sa = src[s + 3] & 0xFF;
        if (sa == 255) {
            System.arraycopy(src, s, dst, d, 4);
            return;
        }
        if (sa == 0) {
            return;
        }
        int da = dst[d + 3] & 0xFF;
        int oa = sa + da * (255 - sa) / 255;
        for (int k = 0; k < 3; k++) {
            int sc = src[s + k] & 0xFF, dc = dst[d + k] & 0xFF;
            dst[d + k] = (byte) (oa == 0 ? 0 : (sc * sa + dc * da * (255 - sa) / 255) / oa);
        }
        dst[d + 3] = (byte) oa;
    }

    private static List<Chunk> chunks(byte[] png) {
        if (png.length < 8 || png[0] != (byte) 0x89 || png[1] != 'P') {
            return null;
        }
        List<Chunk> out = new ArrayList<>();
        ByteBuffer b = ByteBuffer.wrap(png);
        int i = 8;
        while (i + 8 <= png.length) {
            int n = b.getInt(i);
            if (n < 0 || i + 12 + n > png.length) {
                return null;
            }
            String type = new String(png, i + 4, 4, StandardCharsets.ISO_8859_1);
            byte[] d = new byte[n];
            System.arraycopy(png, i + 8, d, 0, n);
            out.add(new Chunk(type, d));
            i += 12 + n;
            if (type.equals("IEND")) {
                break;
            }
        }
        return out;
    }

    private static void write(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] t = type.getBytes(StandardCharsets.ISO_8859_1);
        ByteBuffer len = ByteBuffer.allocate(4).putInt(0, data.length);
        out.writeBytes(len.array());
        out.writeBytes(t);
        out.writeBytes(data);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(data);
        out.writeBytes(ByteBuffer.allocate(4).putInt(0, (int) crc.getValue()).array());
    }
}
