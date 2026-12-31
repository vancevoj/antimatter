package ee.vance.antimatter.scale;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.gpu.CommandEncoder;
import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.gpu.GpuBuffer;
import ee.vance.antimatter.gpu.GpuDevice;
import ee.vance.antimatter.gpu.GpuFormat;
import ee.vance.antimatter.gpu.GpuTexture;
import ee.vance.antimatter.gpu.GuestState;
import ee.vance.antimatter.gpu.Pipeline;
import ee.vance.antimatter.gpu.PipelineDesc;
import ee.vance.antimatter.gpu.RenderPass;
import ee.vance.antimatter.gpu.RenderTarget;
import ee.vance.antimatter.present.GpuSpan;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Locale;

/**
 * Upscale sharpening ({@code render.upscaleSharpening}): the render scale's upscale as one full-screen pass
 * ({@code shaders/gpu/upscale_sharpen}) that reads the scaled image with bilinear filtering and applies contrast
 * adaptive sharpening, in place of the plain linear blit. Used by the plain world's upscale ({@link RenderScale}) and,
 * through {@code ShaderBridge}, by the shader pack add-on's. Only below 100 percent: at full size nothing runs.
 *
 * <p>Resolved in order: safe mode (off), the
 * player's choice, then Auto (half strength). A pass that cannot be built or fails turns it off for the session; the
 * caller then copies with the linear blit as before.
 */
public final class Sharpen {
    /** Auto's strength (0..1). */
    public static final float AUTO = 0.5f;
    static final GpuSpan SPAN = new GpuSpan();

    private static Pipeline pipeline;
    private static GpuBuffer params;
    private static ByteBuffer staging;
    private static final float[] written = new float[8];
    private static boolean broken;
    private static String brokenWhy;
    private static GpuTexture borrowed;
    private static int borrowedName, borrowedW, borrowedH;
    private static long passes;
    private static com.mojang.blaze3d.pipeline.RenderTarget targetOf;
    private static RenderTarget target;
    private static int lastSrcW, lastSrcH, lastDstW, lastDstH;

    private Sharpen() {
    }

    /** The strength now (0: off, else 0..1]. Cheap enough for every frame. */
    public static float strength() {
        return resolve(Config.safeMode(), Config.sharpenMode);
    }

    /** The resolution order, free of game state. */
    static float resolve(boolean safe, String mode) {
        if (safe) return 0f;
        return modeStrength(mode);
    }

    /** A Video Settings mode as a strength: auto is {@link #AUTO}, off 0, a percent its fraction. */
    static float modeStrength(String mode) {
        if (mode == null || "auto".equals(mode)) return AUTO;
        if ("off".equals(mode)) return 0f;
        try {
            return Math.max(0f, Math.min(1f, Integer.parseInt(mode) / 100f));
        } catch (NumberFormatException bad) {
            return AUTO;
        }
    }

    /**
     * The negative neighbour weight at full adaptive amount for a strength: -1/8 at 0 (the mildest), -1/5 at 1 (the
     * strongest that stays stable). The pass scales it per pixel by the local contrast.
     */
    static float lobe(float strength) {
        float s = Math.max(0f, Math.min(1f, strength));
        return -1f / (8f + (5f - 8f) * s);
    }

    /** Whether the pass will run for a {@code sw} x {@code sh} image shown at {@code dw} x {@code dh}. */
    public static boolean wanted(int sw, int sh, int dw, int dh) {
        return !broken && (sw < dw || sh < dh) && strength() > 0f;
    }

    /**
     * Upscales the color texture {@code name} (its top left {@code sw} x {@code sh} of {@code texW} x {@code texH},
     * RGBA8) onto all of {@code dst} (a vanilla render target) with sharpening. Color only: depth and stencil are left
     * as they were. False when it did not draw (full size, off, unsupported or failed): the caller copies as before.
     * Render thread; GL and pass state come back as they were, framebuffer bindings included.
     */
    public static boolean upscale(int name, int sw, int sh, int texW, int texH,
                                  com.mojang.blaze3d.pipeline.RenderTarget dst) {
        int dw = dst.width, dh = dst.height;
        if (name <= 0 || sw <= 0 || sh <= 0 || texW < sw || texH < sh || !wanted(sw, sh, dw, dh)) return false;
        float strength = strength();
        try {
            GpuDevice d = Gpu.device();
            GuestState guest = d.guest();
            if (guest == null) {
                fail("no shared GL state on this backend");
                return false;
            }
            if (!ready(d)) return false;
            if (borrowed == null || borrowedName != name || borrowedW != texW || borrowedH != texH) {
                borrowed = guest.borrowTexture2D(name, GpuFormat.RGBA8, texW, texH);
                borrowedName = name;
                borrowedW = texW;
                borrowedH = texH;
            }
            CommandEncoder e = d.encoder();
            write(e, (float) sw / texW / dw, (float) sh / texH / dh, 1f / texW, 1f / texH, lobe(strength),
                    (sw - 0.5f) / texW, (sh - 0.5f) / texH);
            // one wrapper per vanilla target instead of one per frame (it reads the target's fields at each use)
            if (targetOf != dst || target == null) {
                target = d.vanillaTarget(dst);
                targetOf = dst;
            }
            boolean timed = SpanSampling.due(passes);
            if (timed) SPAN.begin();
            RenderPass p = e.beginPass(target);
            try {
                p.setPipeline(pipeline);
                p.setTexture(0, borrowed, RenderPass.Sampler.LINEAR_CLAMP);
                p.setUniformBuffer(1, params, 0, 32);
                p.draw(0, 3);
            } finally {
                // closed even when a call above throws: the shared pass object stays usable and GL state comes back
                p.end();
            }
            if (timed) SPAN.end();
            passes++;
            lastSrcW = sw;
            lastSrcH = sh;
            lastDstW = dw;
            lastDstH = dh;
            return true;
        } catch (Throwable t) {
            fail(t.toString());
            return false;
        }
    }

    private static boolean ready(GpuDevice d) {
        if (pipeline != null) return true;
        pipeline = d.createPipeline(PipelineDesc.of("upscale sharpen", "upscale_sharpen")
                .sampler("Source").uniformBuffer("Upscale"));
        params = d.createBuffer("upscale sharpen parameters", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 32);
        staging = MemoryUtil.memAlloc(32);
        java.util.Arrays.fill(written, Float.NaN);
        return true;
    }

    /** Uploads the two parameter vectors only when one of them changed. */
    private static void write(CommandEncoder e, float... v) {
        boolean same = true;
        for (int i = 0; i < 7; i++) {
            if (Float.compare(written[i], v[i]) != 0) {
                same = false;
                break;
            }
        }
        if (same) return;
        staging.clear();
        for (int i = 0; i < 7; i++) {
            staging.putFloat(i * 4, v[i]);
            written[i] = v[i];
        }
        staging.putFloat(28, 0f);
        staging.limit(32);
        e.writeBuffer(params, 0, staging);
    }

    private static void fail(String why) {
        broken = true;
        brokenWhy = why;
        Log.warn("Upscale sharpening: off for this session, the linear upscale is used instead (" + why + ")");
    }

    private static String source() {
        if (Config.safeMode()) return "safe mode";
        return "auto".equals(Config.sharpenMode) ? "auto" : "set";
    }

    /** For /antimatter scale. */
    public static String line() {
        if (broken) return "Upscale sharpening: off for this session (" + brokenWhy + ")";
        float s = strength();
        String head = String.format(Locale.ROOT, "Upscale sharpening: %s, %s", source(),
                s <= 0f ? "off" : Math.round(s * 100f) + "% strength");
        if (passes == 0) return head + ", no scaled frame yet";
        String span = SPAN.samples() > 0 ? String.format(Locale.ROOT, ", %.3f ms GPU", SPAN.avgNs() / 1e6) : "";
        return head + String.format(Locale.ROOT, ", %d passes, last %dx%d to %dx%d%s", passes, lastSrcW, lastSrcH,
                lastDstW, lastDstH, span);
    }
}
