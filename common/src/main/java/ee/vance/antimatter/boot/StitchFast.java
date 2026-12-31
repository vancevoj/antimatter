package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.texture.Stitcher;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Atlas stitcher without the quadratic re-walk ({@code boot.stitchFast}); see {@code StitcherRegionMixin}. */
public final class StitchFast {
    private static final ThreadLocal<Boolean> PLAIN = ThreadLocal.withInitial(() -> false);
    private static final AtomicInteger atlases = new AtomicInteger(), sprites = new AtomicInteger();
    private static final AtomicLong nanos = new AtomicLong();

    private StitchFast() {
    }

    public static boolean active() {
        return Feature.BOOT_STITCH_FAST.on() && !PLAIN.get();
    }

    public static <T extends Stitcher.Entry> void stitched(int count, long ns, int maxW, int maxH, int mip) {
        if (PLAIN.get()) {
            return;
        }
        atlases.incrementAndGet();
        sprites.addAndGet(count);
        nanos.addAndGet(ns);
    }

    public static String report() {
        return String.format("Atlas stitch: %d atlases, %d sprites, %.0f ms stitching", atlases.get(), sprites.get(), nanos.get() / 1e6);
    }
}
