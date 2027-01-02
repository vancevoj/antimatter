package rip.antimatter.start;

import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/** The small pictures of the title screen, put together on one sheet. */
final class StartAtlas {
    /** A picture with its place on the sheet (set by {@link #finish}). */
    static final class Image {
        private final int width, height;
        private final ByteBuffer pixels;
        private final boolean ours;
        int x = -1, y = -1;
        boolean used;

        private Image(int width, int height, ByteBuffer pixels, boolean ours) {
            this.width = width;
            this.height = height;
            this.pixels = pixels;
            this.ours = ours;
        }

        int width() {
            return width;
        }

        int height() {
            return height;
        }

        boolean solid(int px, int py) {
            return pixels.get((py * width + px) * 4 + 3) != 0;
        }
    }

    private static final int GAP = 1;
    private final List<Image> images = new ArrayList<>();
    final Image white = picture(1, 1, new int[]{-1});
    int width, height;
    ByteBuffer sheet;

    /** Pixels as red, green, blue, alpha, top row first. */
    static ByteBuffer png(byte[] file, int[] size) throws IOException {
        ByteBuffer in = MemoryUtil.memAlloc(file.length);
        try (MemoryStack st = MemoryStack.stackPush()) {
            in.put(file).flip();
            IntBuffer w = st.mallocInt(1), h = st.mallocInt(1), c = st.mallocInt(1);
            ByteBuffer out = STBImage.stbi_load_from_memory(in, w, h, c, 4);
            if (out == null) throw new IOException("picture not readable: " + STBImage.stbi_failure_reason());
            size[0] = w.get(0);
            size[1] = h.get(0);
            return out;
        } finally {
            MemoryUtil.memFree(in);
        }
    }

    Image decode(byte[] file) throws IOException {
        int[] size = new int[2];
        ByteBuffer px = png(file, size);
        return add(new Image(size[0], size[1], px, false));
    }

    Image picture(int w, int h, int[] argb) {
        ByteBuffer b = MemoryUtil.memAlloc(w * h * 4);
        for (int i = 0; i < w * h; i++) b.put(i * 4, (byte) (argb[i] >> 16)).put(i * 4 + 1, (byte) (argb[i] >> 8)).put(i * 4 + 2, (byte) argb[i]).put(i * 4 + 3, (byte) (argb[i] >>> 24));
        return add(new Image(w, h, b, true));
    }

    /** Pixels as they are kept on the card: red, green, blue, alpha. */
    Image picture(int w, int h, byte[] rgba) {
        ByteBuffer b = MemoryUtil.memAlloc(w * h * 4);
        b.put(0, rgba, 0, w * h * 4);
        return add(new Image(w, h, b, true));
    }

    private synchronized Image add(Image i) {
        images.add(i);
        return i;
    }

    /** Finds a place for every picture that is drawn and copies it there. Rows of falling height, one free pixel between two. */
    void finish(int limit) throws IOException {
        List<Image> l = new ArrayList<>(images);
        l.removeIf(i -> !i.used && i != white);
        l.sort((a, b) -> b.height != a.height ? b.height - a.height : b.width - a.width);
        width = 512;
        for (Image i : l) width = Math.max(width, i.width);
        int x = 0, y = 0, row = 0;
        for (Image i : l) {
            if (x + i.width > width) {
                x = 0;
                y += row + GAP;
                row = 0;
            }
            i.x = x;
            i.y = y;
            row = Math.max(row, i.height);
            x += i.width + GAP;
        }
        height = y + row;
        if (width > limit || height > limit) throw new IOException("the pictures do not fit on one sheet");
        sheet = MemoryUtil.memCalloc(width * height * 4);
        for (Image i : l) for (int r = 0; r < i.height; r++)
            MemoryUtil.memCopy(MemoryUtil.memAddress(i.pixels) + (long) r * i.width * 4, MemoryUtil.memAddress(sheet) + ((long) (i.y + r) * width + i.x) * 4, i.width * 4L);
    }

    /** The single pictures are not needed once the sheet is made. */
    synchronized void free() {
        for (Image i : images) if (i.ours) MemoryUtil.memFree(i.pixels);
        else STBImage.stbi_image_free(i.pixels);
        images.clear();
        if (sheet != null) MemoryUtil.memFree(sheet);
        sheet = null;
    }
}
