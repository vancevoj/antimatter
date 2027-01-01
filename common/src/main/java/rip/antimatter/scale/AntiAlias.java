package rip.antimatter.scale;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * {@code render.antiAlias}: edges are smooth and far land does not flicker. Every frame draws the world moved by a part of a pixel ({@link Steps}), and
 * before the hand comes the frames are put together ({@code shaders/gpu/steady}, the same program as on every other version). The hand, the interface and
 * everything after them are not touched. Through the game's own device, so Vulkan and OpenGL take the same way.
 */
public final class AntiAlias {
    private static final int SIZE = 64 + 3 * 16;
    private static final RenderPassLayout MEAN = RenderPassLayout.simple("Antimatter anti-aliasing", GpuFormat.RGBA16_FLOAT);
    private static final RenderPipeline mix = RenderPipeline.builder().withLocation(id("steady")).withVertexShader(id("steady")).withFragmentShader(id("steady"))
            .withBindGroupLayout(BindGroupLayout.builder().withUniform("World", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("Depth", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("Before", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("Dry", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("Steady", UniformType.UNIFORM_BUFFER).build())
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withColorTargetState(ColorTargetState.DEFAULT).build();
    private static final RenderPipeline show = RenderPipeline.builder().withLocation(id("steady_show")).withVertexShader(id("steady_show")).withFragmentShader(id("steady_show"))
            .withBindGroupLayout(BindGroupLayout.builder().withUniform("Mean", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("Show", UniformType.UNIFORM_BUFFER).build())
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withColorTargetState(ColorTargetState.DEFAULT).build();

    private static final Steps STEPS = new Steps();
    private static final Matrix4f projection = new Matrix4f(), back = new Matrix4f();
    private static boolean moved, broken, kept, nearIsMore;
    private static PipelineCache compiled;
    private static GpuBuffer numbers, sharp;
    private static ByteBuffer staging;
    private static final TextureTarget[] mean = new TextureTarget[2];
    private static int now;
    private static long last, frames;
    private static float written = Float.NaN;

    private AntiAlias() {
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath("antimatter", "scale/" + name);
    }

    /** Whether the world of this frame is to be smoothed. Render thread. */
    public static boolean wanted() {
        return Feature.ANTI_ALIAS.on() && !broken && !Config.safeMode();
    }

    /** GameRenderer.renderLevel, on the projection of the world right before the game begins to use it. */
    public static void project(Matrix4f p, RenderTarget main, CameraRenderState camera, int width, int height) {
        moved = false;
        if (!wanted()) return;
        int w = RenderScale.width(main, camera, width, height);
        if (w <= 0) return;
        projection.set(p);
        // Which way the depth grows is the game's choice: a near point and a far one tell.
        Vector4f a = p.transform(new Vector4f(0, 0, -1, 1)), b = p.transform(new Vector4f(0, 0, -50, 1));
        nearIsMore = a.z / a.w > b.z / b.w;
        STEPS.next(w < main.width);
        STEPS.move(p, w, RenderScale.height(main, w));
        moved = true;
    }

    /** The finished world onto the window's picture. False: it was not drawn, and the caller copies it as without all this. */
    static boolean finish(RenderTarget world, RenderTarget main, CameraRenderState camera, float rain) {
        if (!moved) {
            kept = false;
            return false;
        }
        moved = false;
        try {
            var device = RenderSystem.getDevice();
            ready(main.width, main.height);
            long time = System.nanoTime();
            var at = camera.pos;
            boolean known = STEPS.frame(projection, camera.viewRotationMatrix, at.x, at.y, at.z, device.getDeviceInfo().isZZeroToOne(), back) && kept && time - last < 500_000_000L;
            double seconds = (time - last) / 1e9;
            CommandEncoder e = device.createCommandEncoder();
            staging.clear();
            back.get(0, staging);
            float share = Steps.share(seconds, STEPS.still());
            // Rain is drawn with everything else here. While it falls the mean goes over no longer than the eye itself needs, so no drop fades away.
            if (rain > 0) share = Math.max(share, rain * (float) (1 - Math.exp(-seconds / .025)));
            staging.putFloat(64, world.width).putFloat(68, world.height).putFloat(72, main.width).putFloat(76, main.height);
            staging.putFloat(80, STEPS.moveX()).putFloat(84, STEPS.moveY()).putFloat(88, share).putFloat(92, known ? 1 : 0);
            staging.putFloat(96, nearIsMore ? 1 : 0).putFloat(100, 0).putFloat(104, STEPS.still() ? 1 : 0).putFloat(108, 0);
            e.writeToBuffer(numbers.slice(), staging.limit(SIZE));
            float lobe = -1f / (world.width < main.width ? 6.2f : 9f) * Math.min(1, 2 * Sharpen.strength());
            if (lobe != written) {
                staging.clear();
                staging.putFloat(0, lobe).putFloat(4, 0).putFloat(8, 0).putFloat(12, 0);
                e.writeToBuffer(sharp.slice(), staging.limit(16));
                written = lobe;
            }
            var near = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            RenderPassDescriptor.Builder d = RenderPassDescriptor.builder(() -> "Anti-aliasing", MEAN);
            d.withAttachmentDontLoad(mean[now ^ 1].getColorTextureView());
            try (RenderPass pass = e.createRenderPass(d.build())) {
                pass.setPipeline(compiled(mix, pass));
                pass.setUniform("World", world.getColorTextureView(), near);
                pass.setUniform("Depth", world.getDepthTextureView(), near);
                pass.setUniform("Before", mean[now].getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                pass.setUniform("Dry", world.getColorTextureView(), near);
                pass.setUniform("Steady", numbers.slice());
                pass.draw(3, 1, 0, 0);
            }
            now ^= 1;
            d = RenderPassDescriptor.builder(() -> "Anti-aliasing to the window", RenderPassLayouts.COLOR_ONLY);
            d.withAttachmentDontLoad(main.getColorTextureView());
            try (RenderPass pass = e.createRenderPass(d.build())) {
                pass.setPipeline(compiled(show, pass));
                pass.setUniform("Mean", mean[now].getColorTextureView(), near);
                pass.setUniform("Show", sharp.slice());
                pass.draw(3, 1, 0, 0);
            }
            last = time;
            kept = true;
            frames++;
            return true;
        } catch (Throwable t) {
            broken = true;
            Guard.fail(Feature.ANTI_ALIAS, t);
            return false;
        }
    }

    private static void ready(int w, int h) {
        var device = RenderSystem.getDevice();
        if (numbers == null) {
            numbers = device.createBuffer(() -> "Antimatter anti-aliasing", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, SIZE);
            sharp = device.createBuffer(() -> "Antimatter anti-aliasing, sharpness", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 16);
            staging = MemoryUtil.memAlloc(SIZE);
        }
        if (mean[0] != null && mean[0].width == w && mean[0].height == h) return;
        kept = false;
        for (int i = 0; i < 2; i++) {
            if (mean[i] == null) mean[i] = new TextureTarget("Antimatter anti-aliasing " + i, w, h, GpuFormat.RGBA16_FLOAT, null);
            else mean[i].resize(w, h);
        }
    }

    private static CompiledRenderPipeline compiled(RenderPipeline p, RenderPass pass) {
        if (compiled == null) compiled = new PipelineCache(RenderSystem.getPipelineBuilder(), new Texts());
        CompiledRenderPipeline c = compiled.get(p, pass.activeSubpass());
        if (c == null) throw new IllegalStateException("the pipeline " + p.getLocation() + " does not compile");
        return c;
    }

    /** The programs are files of our own: no resource pack can replace them, and a reload does not touch them. */
    private static final class Texts implements ShaderSource {
        @Override
        public String getShader(Identifier id, ShaderType type) {
            String file = "/assets/antimatter/shaders/gpu/" + id.getPath().substring("scale/".length()) + (type == ShaderType.VERTEX ? ".vsh" : ".fsh");
            try (InputStream in = AntiAlias.class.getResourceAsStream(file)) {
                return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (java.io.IOException e) {
                return null;
            }
        }

        @Override
        public CachedIncludeSource getInclude(Identifier id) {
            return null;
        }

        @Override
        public void close() {
        }
    }

    /** The memory of the last frames goes while nobody smooths. */
    static void free() {
        kept = false;
        STEPS.forget();
        for (int i = 0; i < 2; i++) {
            if (mean[i] != null) mean[i].destroyBuffers();
            mean[i] = null;
        }
    }

    static void close() {
        free();
        if (compiled != null) compiled.close();
        compiled = null;
    }

    public static String line() {
        return broken ? "Anti-aliasing: off for this session" : !wanted() ? "Anti-aliasing: off" : "Anti-aliasing: " + frames + " frames";
    }
}
