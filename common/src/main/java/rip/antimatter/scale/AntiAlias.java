package rip.antimatter.scale;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.gpu.CommandEncoder;
import rip.antimatter.gpu.Gpu;
import rip.antimatter.gpu.GpuBuffer;
import rip.antimatter.gpu.GpuDevice;
import rip.antimatter.gpu.GpuFormat;
import rip.antimatter.gpu.GpuTexture;
import rip.antimatter.gpu.GuestState;
import rip.antimatter.gpu.Pipeline;
import rip.antimatter.gpu.PipelineDesc;
import rip.antimatter.gpu.RenderPass;
import rip.antimatter.gpu.RenderTarget;
import rip.antimatter.present.GpuSpan;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Locale;

/**
 * {@code render.antiAlias}: edges are smooth and far land does not flicker. Every frame draws the world moved by a part of a pixel ({@link Steps}), and
 * before the hand comes the frames are put together ({@code shaders/gpu/steady}). The hand, the interface and everything after them are not touched.
 *
 * <p>The world is in a picture of its own for it, the one {@link RenderScale} has anyway. Smaller than the window it gets its full detail back from
 * several frames, in place of the sharpened enlargement.
 */
public final class AntiAlias {
    private static final int SIZE = 64 + 3 * 16;
    static final GpuSpan SPAN = new GpuSpan();

    private static final Steps STEPS = new Steps();
    private static final Matrix4f projection = new Matrix4f(), turn = new Matrix4f(), back = new Matrix4f();
    /** The world's picture of this frame has been moved. */
    private static boolean moved;
    private static boolean wet;
    private static boolean broken;
    private static Pipeline mix, show;
    private static GpuBuffer numbers, sharp;
    private static ByteBuffer staging;
    private static final GpuTexture[] mean = new GpuTexture[2];
    private static final RenderTarget[] into = new RenderTarget[2];
    private static GpuTexture dry;
    private static RenderTarget dryTarget;
    private static int now;
    private static boolean kept;
    private static long last, frames;
    private static float written = Float.NaN;

    private AntiAlias() {
    }

    /** Whether the world of this frame is to be smoothed. Render thread. */
    public static boolean wanted() {
        return Feature.ANTI_ALIAS.on() && !broken && !Config.safeMode();
    }

    /** GameRenderer.renderLevel, on the projection of the world right before the game begins to use it. */
    public static void project(Matrix4f p) {
        moved = false;
        if (!RenderScale.swapped || !wanted()) return;
        var w = Minecraft.getInstance().getMainRenderTarget();
        move(p, w.width, w.height);
    }

    private static void move(Matrix4f p, int width, int height) {
        projection.set(p);
        STEPS.next(width < Minecraft.getInstance().getWindow().getWidth());
        STEPS.move(p, width, height);
        moved = true;
        wet = false;
    }

    /** Right before rain and snow: what the world is without them. */
    public static void beforeWeather(float falls) {
        if (!moved || falls <= 0 || !RenderScale.swapped) return;
        try {
            var w = Minecraft.getInstance().getMainRenderTarget();
            GpuDevice d = Gpu.device();
            if (dry == null || dry.width() != w.width || dry.height() != w.height) {
                close(dryTarget, dry);
                dry = d.createTexture("world before rain", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA8, w.width, w.height);
                dryTarget = d.createTarget("world before rain", dry, null);
            }
            d.encoder().copy(d.vanillaTarget(w), dryTarget, 0, 0, w.width, w.height, CommandEncoder.ASPECT_COLOR);
            wet = true;
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** The finished world onto the window's picture. False: it was not drawn, and the caller copies it as without all this. */
    static boolean finish(com.mojang.blaze3d.pipeline.RenderTarget world, com.mojang.blaze3d.pipeline.RenderTarget main) {
        if (!moved) {
            kept = false;
            return false;
        }
        moved = false;
        return put(world.getColorTextureId(), world.getDepthTextureId(), world.width, world.height, wet ? dry : null, wet ? 1 : 0, main);
    }

    private static boolean put(int color, int depth, int w, int h, GpuTexture rain, int kind, com.mojang.blaze3d.pipeline.RenderTarget main) {
        try {
            GpuDevice d = Gpu.device();
            GuestState guest = d.guest();
            ready(d, main.width, main.height);
            Camera eye = Minecraft.getInstance().gameRenderer.getMainCamera();
            var at = eye.getPosition();
            turn.rotation(new Quaternionf().rotationX((float) Math.toRadians(eye.getXRot())).rotateY((float) Math.toRadians(eye.getYRot() + 180)));
            long time = System.nanoTime();
            boolean known = STEPS.frame(projection, turn, at.x, at.y, at.z, false, back) && kept && time - last < 500_000_000L;
            CommandEncoder e = d.encoder();
            staging.clear();
            back.get(0, staging);
            staging.putFloat(64, w).putFloat(68, h).putFloat(72, main.width).putFloat(76, main.height);
            staging.putFloat(80, STEPS.moveX()).putFloat(84, STEPS.moveY()).putFloat(88, Steps.share((time - last) / 1e9, STEPS.still())).putFloat(92, known ? 1 : 0);
            staging.putFloat(96, 0).putFloat(100, kind).putFloat(104, STEPS.still() ? 1 : 0).putFloat(108, 0);
            staging.limit(SIZE);
            e.writeBuffer(numbers, 0, staging);
            float lobe = -1f / (w < main.width ? 6.2f : 9f) * Math.min(1, 2 * Sharpen.strength());
            if (lobe != written) {
                staging.clear();
                staging.putFloat(0, lobe).putFloat(4, 0).putFloat(8, 0).putFloat(12, 0).limit(16);
                e.writeBuffer(sharp, 0, staging);
                written = lobe;
            }
            GpuTexture source = guest.borrowTexture2D(color, GpuFormat.RGBA8, w, h);
            boolean timed = SpanSampling.due(frames);
            if (timed) SPAN.begin();
            RenderPass p = e.beginPass(into[now ^ 1]);
            try {
                p.setPipeline(mix);
                p.setTexture(0, source, RenderPass.Sampler.NEAREST_CLAMP);
                p.setTexture(1, guest.borrowTexture2D(depth, GpuFormat.DEPTH_VANILLA, w, h), RenderPass.Sampler.NEAREST_CLAMP);
                p.setTexture(2, mean[now], RenderPass.Sampler.LINEAR_CLAMP);
                p.setTexture(3, rain == null ? source : rain, RenderPass.Sampler.NEAREST_CLAMP);
                p.setUniformBuffer(4, numbers, 0, SIZE);
                p.draw(0, 3);
            } finally {
                p.end();
            }
            now ^= 1;
            p = e.beginPass(d.vanillaTarget(main));
            try {
                p.setPipeline(show);
                p.setTexture(0, mean[now], RenderPass.Sampler.NEAREST_CLAMP);
                p.setUniformBuffer(1, sharp, 0, 16);
                p.draw(0, 3);
            } finally {
                p.end();
            }
            if (timed) SPAN.end();
            last = time;
            kept = true;
            frames++;
            return true;
        } catch (Throwable t) {
            fail(t);
            return false;
        }
    }

    private static void ready(GpuDevice d, int w, int h) {
        if (mix == null) {
            mix = d.createPipeline(PipelineDesc.of("anti-aliasing", "steady").sampler("World").sampler("Depth").sampler("Before").sampler("Dry").uniformBuffer("Steady"));
            show = d.createPipeline(PipelineDesc.of("anti-aliasing to the window", "steady_show").sampler("Mean").uniformBuffer("Show"));
            numbers = d.createBuffer("anti-aliasing", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, SIZE);
            sharp = d.createBuffer("anti-aliasing sharpness", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 16);
            staging = MemoryUtil.memAlloc(SIZE);
        }
        if (mean[0] != null && mean[0].width() == w && mean[0].height() == h) return;
        free();
        for (int i = 0; i < 2; i++) {
            mean[i] = d.createTexture("anti-aliasing", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA16F, w, h);
            into[i] = d.createTarget("anti-aliasing", mean[i], null);
        }
    }

    /** The memory of the last frames goes while nobody smooths. */
    static void free() {
        kept = false;
        STEPS.forget();
        if (mean[0] == null && dry == null) return;
        close(into[0], into[1], mean[0], mean[1], dryTarget, dry);
        mean[0] = mean[1] = dry = null;
        into[0] = into[1] = dryTarget = null;
    }

    private static void close(AutoCloseable... all) {
        for (AutoCloseable c : all) {
            try {
                if (c != null) c.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void fail(Throwable t) {
        broken = true;
        moved = false;
        Guard.fail(Feature.ANTI_ALIAS, t);
    }

    public static String line() {
        if (broken) return "Anti-aliasing: off for this session";
        if (!wanted()) return "Anti-aliasing: off";
        return "Anti-aliasing: " + frames + " frames" + (SPAN.samples() > 0 ? String.format(Locale.ROOT, ", %.3f ms GPU", SPAN.avgNs() / 1e6) : "");
    }
}
