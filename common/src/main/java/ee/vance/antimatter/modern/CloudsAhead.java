package ee.vance.antimatter.modern;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.util.Util;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Locale;

/**
 * Clouds ({@code render.clouds}). Whenever the camera or the wind crosses into another cloud cell the game makes the
 * list of all cloud faces anew, up to the horizon, within that frame. Here the lists of the two cells that can come
 * next are made beforehand on another thread by the game's own code, and the frame only copies one. Anything else
 * (a turn, another height, another setting) goes the game's way.
 */
public final class CloudsAhead {
    /** The game's method that fills a buffer, for a cell. Reads nothing but its arguments and the cloud picture. */
    public interface Builder {
        void build(ByteBuffer to, int x, int z);
    }

    private static final class Job {
        Object picture, height;
        int x, z, radius, size, bytes;
        boolean fancy;
        ByteBuffer list;
        volatile boolean busy, done;

        boolean fits(Object picture, Object height, int x, int z, boolean fancy, int radius, int size) {
            return done && this.picture == picture && this.height == height && this.x == x && this.z == z && this.fancy == fancy && this.radius == radius && this.size == size;
        }
    }

    private static final Job[] JOBS = {new Job(), new Job()};
    private static int lastX, lastZ, stepX = 1, stepZ = 1, checks;
    private static long ready, made, nanos;

    private CloudsAhead() {
    }

    /** In place of the game's own call. {@code picture} gives the cloud picture that counts right now. */
    public static void build(ByteBuffer to, java.util.function.Supplier<Object> picture, Object height, int x, int z, boolean fancy, int radius, Builder game) {
        long t = System.nanoTime();
        int size = to.remaining(), from = to.position();
        Job hit = null;
        if (Feature.CLOUDS.on()) for (Job j : JOBS) if (j.fits(picture.get(), height, x, z, fancy, radius, size)) hit = j;
        if (hit != null) {
            MemoryUtil.memCopy(MemoryUtil.memAddress(hit.list, 0), MemoryUtil.memAddress(to), hit.bytes);
            to.position(from + hit.bytes);
            ready++;
            if (checks < 8) same(hit, x, z, size, game);
        } else {
            game.build(to, x, z);
            made++;
        }
        nanos += System.nanoTime() - t;
        if (!Feature.CLOUDS.on()) return;
        if (Math.abs(x - lastX) + Math.abs(z - lastZ) < 4) { // not a jump
            if (x != lastX) stepX = Integer.signum(x - lastX);
            if (z != lastZ) stepZ = Integer.signum(z - lastZ);
        }
        lastX = x;
        lastZ = z;
        ahead(JOBS[0], picture, height, x + stepX, z, fancy, radius, size, game);
        ahead(JOBS[1], picture, height, x, z + stepZ, fancy, radius, size, game);
    }

    private static void ahead(Job j, java.util.function.Supplier<Object> picture, Object height, int x, int z, boolean fancy, int radius, int size, Builder game) {
        Object p = picture.get();
        if (j.busy || p == null || j.fits(p, height, x, z, fancy, radius, size)) return;
        j.done = false;
        j.busy = true;
        j.picture = p;
        j.height = height;
        j.x = x;
        j.z = z;
        j.fancy = fancy;
        j.radius = radius;
        if (j.size != size) {
            if (j.list != null) MemoryUtil.memFree(j.list);
            j.list = MemoryUtil.memAlloc(size);
            j.size = size;
        }
        Util.backgroundExecutor().execute(() -> {
            try {
                j.list.clear();
                game.build(j.list, x, z);
                j.bytes = j.list.position();
                j.done = picture.get() == p; // resource packs changed meanwhile: a list of two pictures
            } catch (Throwable t) {
                Guard.fail(Feature.CLOUDS, t);
            } finally {
                j.busy = false;
            }
        });
    }

    /** The first lists are held against one the game makes now. */
    private static void same(Job j, int x, int z, int size, Builder game) {
        checks++;
        ByteBuffer ref = MemoryUtil.memAlloc(size);
        try {
            game.build(ref, x, z);
            if (ref.position() != j.bytes || !ref.flip().equals(j.list.duplicate().position(0).limit(j.bytes))) Guard.disable(Feature.CLOUDS, "a cloud list came out different");
        } finally {
            MemoryUtil.memFree(ref);
        }
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Clouds: %d lists were ready when needed, %d made within the frame, %.2f ms each, %d compared with the game's", ready, made, nanos / 1e6 / Math.max(1, ready + made), checks);
    }
}
