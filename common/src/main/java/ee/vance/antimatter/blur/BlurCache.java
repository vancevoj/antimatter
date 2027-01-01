package ee.vance.antimatter.blur;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.gpu.CommandEncoder;
import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.gpu.GpuDevice;
import ee.vance.antimatter.gpu.GpuFormat;
import ee.vance.antimatter.gpu.GpuTexture;
import ee.vance.antimatter.gpu.OcclusionQuery;
import ee.vance.antimatter.gpu.Pipeline;
import ee.vance.antimatter.gpu.PipelineDesc;
import ee.vance.antimatter.gpu.RenderPass;
import ee.vance.antimatter.gpu.RenderTarget;
import net.minecraft.client.Minecraft;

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
    private static final int RING = 4;

    private static boolean ready;
    private static boolean unsupported;
    private static int width;
    private static int height;
    private static GpuTexture[] input = new GpuTexture[2];
    private static RenderTarget[] inputTarget = new RenderTarget[2];
    private static GpuTexture kept;
    private static RenderTarget keptTarget;
    private static Pipeline compare;
    private static Pipeline copy;
    private static final OcclusionQuery[] QUERIES = new OcclusionQuery[RING];
    private static final boolean[] QUERY_PENDING = new boolean[RING];

    /** Index of {@link #input} holding the image the kept blur was made from. */
    private static int last;
    private static boolean have;
    private static float radius = Float.NaN;
    private static long frame;
    private static long pausedUntil;
    private static int changedRun;
    private static int backoff = 30;

    // stats
    static long reused;
    static long redrawn;
    static long made;

    private BlurCache() {
    }

    /** processBlurEffect: {@code vanilla} runs the blur chain. */
    public static void process(int amount, Runnable vanilla) {
        Minecraft mc = Minecraft.getInstance();
        if (!Feature.BLUR_CACHE.on() || unsupported || !mc.isPaused() || frame < pausedUntil) {
            frame++;
            vanilla.run();
            return;
        }
        frame++;
        boolean conditional = false;
        boolean vanillaRan = false;
        GpuDevice d = null;
        try {
            com.mojang.blaze3d.pipeline.RenderTarget main = mc.getMainRenderTarget();
            main.getColorTextureId(); // a read for direct present: from here the main target is a framebuffer object
            if (main.frameBufferId == 0) {
                vanillaRan = true;
                vanilla.run();
                return;
            }
            d = Gpu.device();
            if (!ensure(d, main.width, main.height)) {
                vanillaRan = true;
                vanilla.run();
                return;
            }
            pollQueries();
            CommandEncoder e = d.encoder();
            RenderTarget mainTarget = d.vanillaTarget(main);
            float r = amount;
            int cur = 1 - last;
            e.copy(mainTarget, inputTarget[cur], 0, 0, width, height, CommandEncoder.ASPECT_COLOR);
            if (!have || r != radius) {
                vanillaRan = true;
                vanilla.run();
                e.copy(mainTarget, keptTarget, 0, 0, width, height, CommandEncoder.ASPECT_COLOR);
                last = cur;
                have = true;
                radius = r;
                made++;
                return;
            }
            int slot = (int) (frame % RING);
            OcclusionQuery q = QUERIES[slot];
            if (QUERY_PENDING[slot]) {
                // Every query still belongs to a previous frame. Never reuse a pending query.
                vanillaRan = true;
                vanilla.run();
                have = false;
                return;
            }
            RenderPass p = e.beginPass(keptTarget);
            try {
                p.setPipeline(compare);
                p.setTexture(0, input[cur], RenderPass.Sampler.NEAREST_CLAMP);
                p.setTexture(1, input[last], RenderPass.Sampler.NEAREST_CLAMP);
                p.beginQuery(q);
                try {
                    p.draw(0, 3);
                } finally {
                    p.endQuery();
                }
            } finally {
                p.end();
            }
            QUERY_PENDING[slot] = true;
            e.beginConditional(q, false);
            conditional = true;
            vanillaRan = true;
            vanilla.run();
            e.endConditional();
            conditional = false;
            e.beginConditional(q, true);
            conditional = true;
            RenderPass c = e.beginPass(mainTarget);
            try {
                c.setPipeline(copy);
                c.setTexture(0, kept, RenderPass.Sampler.NEAREST_CLAMP);
                c.draw(0, 3);
            } finally {
                c.end();
            }
            e.endConditional();
            conditional = false;
            e.copy(mainTarget, keptTarget, 0, 0, width, height, CommandEncoder.ASPECT_COLOR);
            // vanilla's last pass cleared the main target's depth to 1.0 (its draws, with the depth test off, write none)
            e.beginPass(mainTarget, 0, 0, width, height, CommandEncoder.CLEAR_DEPTH, 0f, 0f, 0f, 0f, 1f).end();
            last = cur;
        } catch (Throwable t) {
            if (conditional && d != null) {
                try {
                    d.encoder().endConditional();
                } catch (Throwable ignored) {
                }
            }
            Guard.fail(Feature.BLUR_CACHE, t);
            if (!vanillaRan) {
                vanilla.run();
            }
        }
    }

    /** Counts of earlier frames (never waits): several differing frames in a row stop the attempts for a while. */
    private static void pollQueries() {
        for (int i = 0; i < RING; i++) {
            if (!QUERY_PENDING[i]) {
                continue;
            }
            long n = QUERIES[i].poll();
            if (n < 0) {
                continue;
            }
            QUERY_PENDING[i] = false;
            if (n == 0) {
                reused++;
                changedRun = 0;
                backoff = 30;
            } else {
                redrawn++;
                if (++changedRun >= 8) {
                    pausedUntil = frame + backoff;
                    backoff = Math.min(backoff * 2, 960);
                    changedRun = 0;
                }
            }
        }
    }

    private static boolean ensure(GpuDevice d, int w, int h) {
        if (!ready) {
            if (!d.caps().occlusionQueries || !(org.lwjgl.opengl.GL.getCapabilities().OpenGL45 || org.lwjgl.opengl.GL.getCapabilities().GL_ARB_conditional_render_inverted)) {
                unsupported = true;
                Log.info("Menu blur cache: off, the driver has no " + (d.caps().occlusionQueries ? "inverted conditional rendering" : "occlusion queries"));
                return false;
            }
            compare = d.createPipeline(PipelineDesc.of("menu blur compare", "blur_cache_compare")
                    .sampler("Current").sampler("Kept").colorMask(0));
            copy = d.createPipeline(PipelineDesc.of("menu blur copy", "blur_cache_copy").sampler("Source"));
            for (int i = 0; i < RING; i++) {
                QUERIES[i] = d.createOcclusionQuery();
            }
            ready = true;
        }
        if (w != width || h != height || kept == null) {
            free();
            int use = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT;
            for (int i = 0; i < 2; i++) {
                input[i] = d.createTexture("menu blur input " + i, use, GpuFormat.RGBA8, w, h);
                inputTarget[i] = d.createTarget("menu blur input " + i, input[i], null);
            }
            kept = d.createTexture("menu blur kept", use, GpuFormat.RGBA8, w, h);
            keptTarget = d.createTarget("menu blur kept", kept, null);
            width = w;
            height = h;
            have = false;
        }
        return true;
    }

    static void close() {
        free();
        if (compare != null) compare.close();
        if (copy != null) copy.close();
        for (int i = 0; i < RING; ++i) {
            if (QUERIES[i] != null) QUERIES[i].close();
            QUERIES[i] = null;
            QUERY_PENDING[i] = false;
        }
        ready = false;
        compare = copy = null;
    }

    private static void free() {
        for (int i = 0; i < 2; i++) {
            if (inputTarget[i] != null) {
                inputTarget[i].close();
                input[i].close();
                inputTarget[i] = null;
                input[i] = null;
            }
        }
        if (keptTarget != null) {
            keptTarget.close();
            kept.close();
            keptTarget = null;
            kept = null;
        }
        have = false;
    }

    /** /antimatter line. */
    public static String line() {
        return String.format(java.util.Locale.ROOT, "Menu blur cache: %s; kept blur reused %d, redrawn %d, made %d", Feature.BLUR_CACHE.on() ? "on" : "off",
                reused, redrawn, made);
    }
}
