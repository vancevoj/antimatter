package ee.vance.antimatter.modern;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.fx.Foreign;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ARGB;
import net.minecraft.util.Util;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Set;
import java.util.function.Consumer;

/**
 * A screenshot (F2, and the picture of a new world in the world list, taken a second after it is entered) is a copy the
 * graphics card makes; then the game reads it pixel by pixel in the middle of a frame. Where the driver has no cached
 * memory for that (Intel graphics under Linux) this one frame took a third of a second, elsewhere 10 to 50 ms. Here a
 * thread for files reads the copy, in whole rows, and the frames go on. What is done with the picture is done where the
 * game does it, on its own thread.
 */
public final class ShotWork {
    private static volatile long longest;

    private ShotWork() {
    }

    /** Asked once: a mod with a hand in how the picture is read gets the game's own way. */
    private static final class Others {
        static final boolean NONE = Foreign.touchingAny(Set.of(), "net.minecraft.client.Screenshot") == null;
    }

    /** What runs on the game's thread once the graphics card has made the copy. {@code read}: the game's own way. */
    public static Runnable instead(Runnable read, GpuBuffer copy, int width, int height, int smaller, Consumer<NativeImage> then) {
        if (!Feature.SHOT_WORK.on() || smaller < 1 || copy.size() != 4L * width * height || !Others.NONE) return read;
        return () -> {
            GpuBufferSlice.MappedView view = copy.map(true, false);
            Util.ioPool().execute(() -> {
                long t = System.nanoTime();
                NativeImage image = null;
                try {
                    image = image(view.data(), width, height, smaller);
                } catch (Throwable e) {
                    Guard.fail(Feature.SHOT_WORK, e);
                }
                longest = Math.max(longest, System.nanoTime() - t);
                NativeImage done = image;
                Minecraft.getInstance().execute(() -> {
                    view.close();
                    if (done == null) { // the game reads it once more, and says what is wrong with it
                        read.run();
                        return;
                    }
                    copy.close();
                    then.accept(done);
                });
            });
        };
    }

    /** The picture in the copy: the lowest row comes first there, and nothing in it is transparent. Else as the game does it, pixel by pixel. */
    static NativeImage image(ByteBuffer copy, int width, int height, int smaller) {
        NativeImage image = new NativeImage(width / smaller, height / smaller, false);
        try {
            if (smaller == 1) rows(MemoryUtil.memAddress(copy), image.getPointer(), width, height);
            else average(copy, image, width, smaller);
            return image;
        } catch (Throwable e) {
            image.close();
            throw e;
        }
    }

    /** Whole rows at once: the copy may lie in memory that is slow to read, where every single read costs the same. */
    static void rows(long from, long to, int width, int height) {
        long row = 4L * width;
        for (int y = 0; y < height; y++) {
            long at = to + (height - 1 - y) * row;
            MemoryUtil.memCopy(from + y * row, at, row);
            for (long end = at + row; at < end; at += 4) MemoryUtil.memPutInt(at, MemoryUtil.memGetInt(at) | 0xFF000000);
        }
    }

    private static void average(ByteBuffer copy, NativeImage image, int width, int smaller) {
        int across = image.getWidth(), down = image.getHeight(), count = smaller * smaller;
        for (int y = 0; y < down; y++) {
            for (int x = 0; x < across; x++) {
                int red = 0, green = 0, blue = 0;
                for (int i = 0; i < smaller; i++) {
                    for (int j = 0; j < smaller; j++) {
                        int pixel = copy.getInt((x * smaller + i + (y * smaller + j) * width) * 4);
                        red += ARGB.red(pixel);
                        green += ARGB.green(pixel);
                        blue += ARGB.blue(pixel);
                    }
                }
                image.setPixelABGR(x, down - y - 1, ARGB.color(255, red / count, green / count, blue / count));
            }
        }
    }
}
