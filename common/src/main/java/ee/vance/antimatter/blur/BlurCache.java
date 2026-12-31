package ee.vance.antimatter.blur;

import ee.vance.antimatter.core.Feature;

/**
 * Menu blur, reused (frame.blurCache). Vanilla blurs the main target behind a menu with six full-screen passes every
 * frame. While a singleplayer game is paused the world is frozen, so the unblurred image is usually the same frame after
 * frame. Every paused frame:
 * <ol>
 *   <li>the unblurred main target is copied aside (one of two textures, alternating);</li>
 *   <li>a full-screen draw compares it texel for texel with the image the kept blur was made from; an occlusion query
 *       counts the pixels that differ;</li>
 *   <li>conditional rendering on that count (the GPU waits for it, the CPU never does): vanilla's six passes run when
 *       a pixel differs, the kept blur is drawn into the main target when none does;</li>
 *   <li>the main target, now this frame's blur either way, is copied into the kept blur, and its depth is cleared to
 *       1.0 as vanilla's last pass leaves it.</li>
 * </ol>
 * Exact by construction: the kept blur is vanilla's own output for a bit-equal input, same radius, same size, same
 * chain. It costs nothing unless the game is paused; after several frames in a row that differed (an animated menu
 * background, loading terrain) it stops trying for a while. GL only: renderpearl (26.x) has no conditional rendering.
 */
public final class BlurCache {
    // stats
    static long reused;
    static long redrawn;
    static long made;

    private BlurCache() {
    }

    /** /antimatter line. */
    public static String line() {
        return String.format(java.util.Locale.ROOT, "Menu blur cache: %s; kept blur reused %d, redrawn %d, made %d", Feature.BLUR_CACHE.on() ? "on" : "off",
                reused, redrawn, made);
    }
}
