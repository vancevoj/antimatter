package ee.vance.antimatter.start;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Rectangles of the title screen, in the order they are drawn. Written once with pictures, turned into corners when the sheet is known. */
final class StartQuads {
    /** Bytes a corner takes: place (2 numbers), place on the sheet (2 numbers), colour. */
    static final int CORNER = 20;
    private StartAtlas.Image[] images = new StartAtlas.Image[256];
    private float[] numbers = new float[256 * 12];
    /** Four of each: above left, below left, below right, above right. */
    private int[] colors = new int[256 * 4];
    private int count;
    private float cutLeft = Float.NEGATIVE_INFINITY, cutRight = Float.POSITIVE_INFINITY;

    void clear() {
        count = 0;
    }

    int count() {
        return count;
    }

    /** Only what lies between these two edges is drawn (texts too long for their button). */
    void cut(float left, float right) {
        cutLeft = left;
        cutRight = right;
    }

    void uncut() {
        cutLeft = Float.NEGATIVE_INFINITY;
        cutRight = Float.POSITIVE_INFINITY;
    }

    /** u and v in pixels of the picture. place: a b c d e f of a matrix, x' = a x + c y + e, y' = b x + d y + f. */
    void quad(StartAtlas.Image i, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int color, float[] place) {
        quad(i, x0, y0, x1, y1, u0, v0, u1, v1, color, color, color, color, place);
    }

    /** One with a colour for every corner. */
    void light(StartAtlas.Image white, float x0, float y0, float x1, float y1, int topLeft, int topRight, int bottomLeft, int bottomRight) {
        quad(white, x0, y0, x1, y1, .5f, .5f, .5f, .5f, topLeft, topRight, bottomLeft, bottomRight, null);
    }

    private void quad(StartAtlas.Image i, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int tl, int tr, int bl, int br, float[] place) {
        if (x1 <= cutLeft || x0 >= cutRight) return;
        if (x0 < cutLeft) {
            u0 += (u1 - u0) * (cutLeft - x0) / (x1 - x0);
            x0 = cutLeft;
        }
        if (x1 > cutRight) {
            u1 -= (u1 - u0) * (x1 - cutRight) / (x1 - x0);
            x1 = cutRight;
        }
        if (count == images.length) {
            images = Arrays.copyOf(images, count * 2);
            numbers = Arrays.copyOf(numbers, count * 24);
            colors = Arrays.copyOf(colors, count * 8);
        }
        int n = count * 12;
        if (place == null) {
            corner(n, x0, y0);
            corner(n + 2, x0, y1);
            corner(n + 4, x1, y1);
            corner(n + 6, x1, y0);
        } else {
            corner(n, place[0] * x0 + place[2] * y0 + place[4], place[1] * x0 + place[3] * y0 + place[5]);
            corner(n + 2, place[0] * x0 + place[2] * y1 + place[4], place[1] * x0 + place[3] * y1 + place[5]);
            corner(n + 4, place[0] * x1 + place[2] * y1 + place[4], place[1] * x1 + place[3] * y1 + place[5]);
            corner(n + 6, place[0] * x1 + place[2] * y0 + place[4], place[1] * x1 + place[3] * y0 + place[5]);
        }
        corner(n + 8, u0, v0);
        corner(n + 10, u1, v1);
        i.used = true;
        images[count] = i;
        int k = count++ * 4;
        colors[k] = tl;
        colors[k + 1] = bl;
        colors[k + 2] = br;
        colors[k + 3] = tr;
    }

    private void corner(int n, float a, float b) {
        numbers[n] = a;
        numbers[n + 1] = b;
    }

    /** Two triangles a rectangle, as the graphics card reads them. */
    void corners(ByteBuffer out, float sheetWidth, float sheetHeight) {
        out.order(ByteOrder.nativeOrder());
        for (int q = 0; q < count; q++) {
            StartAtlas.Image i = images[q];
            int n = q * 12, k = q * 4, a = abgr(colors[k]), b = abgr(colors[k + 1]), c = abgr(colors[k + 2]), d = abgr(colors[k + 3]);
            float u0 = (i.x + numbers[n + 8]) / sheetWidth, v0 = (i.y + numbers[n + 9]) / sheetHeight, u1 = (i.x + numbers[n + 10]) / sheetWidth, v1 = (i.y + numbers[n + 11]) / sheetHeight;
            put(out, n, u0, v0, a);
            put(out, n + 2, u0, v1, b);
            put(out, n + 4, u1, v1, c);
            put(out, n + 4, u1, v1, c);
            put(out, n + 6, u1, v0, d);
            put(out, n, u0, v0, a);
        }
    }

    private static int abgr(int c) {
        return c & 0xFF00FF00 | (c & 255) << 16 | c >> 16 & 255;
    }

    private void put(ByteBuffer out, int n, float u, float v, int abgr) {
        out.putFloat(numbers[n]).putFloat(numbers[n + 1]).putFloat(u).putFloat(v).putInt(ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? abgr : Integer.reverseBytes(abgr));
    }
}
