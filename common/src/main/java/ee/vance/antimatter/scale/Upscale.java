package ee.vance.antimatter.scale;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.Identifier;

import java.util.Locale;

/**
 * One full-screen pass from the scaled world to the main target, through the game's own graphics device, so Vulkan and
 * OpenGL take the same way. The shaders are texts of our own, compiled apart from the game's list: no resource pack can
 * replace them, and a reload of the resources does not touch them.
 */
public final class Upscale {
    private static final String VERTEX = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require
            layout(location = 0) out vec2 uv;
            void main() {
                vec2 p = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
                gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
                uv = p;
            }
            """;
    private static final String HEAD = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require
            uniform sampler2D InSampler;
            layout(location = 0) in vec2 uv;
            """;
    /** Between the pixels of the smaller picture. */
    private static final String SMOOTH = HEAD + """
            layout(location = 0) out vec4 color;
            void main() {
                color = texture(InSampler, uv);
            }
            """;
    /**
     * The same with contrast adaptive sharpening (after the idea of AMD FidelityFX CAS). The smallest and the largest of
     * five samples say how much a pixel takes: even areas all of it, hard edges little, and the result never leaves the
     * range of the five, so no edge gets a bright or dark rim.
     */
    private static final String SHARP = HEAD + """
            layout(location = 0) out vec4 color;
            void main() {
                vec2 one = 1.0 / vec2(textureSize(InSampler, 0));
                vec4 centre = texture(InSampler, uv);
                vec3 c = centre.rgb;
                vec3 up = texture(InSampler, uv + vec2(0.0, one.y)).rgb;
                vec3 down = texture(InSampler, uv - vec2(0.0, one.y)).rgb;
                vec3 right = texture(InSampler, uv + vec2(one.x, 0.0)).rgb;
                vec3 left = texture(InSampler, uv - vec2(one.x, 0.0)).rgb;
                vec3 lo = min(c, min(min(up, down), min(left, right)));
                vec3 hi = max(c, max(max(up, down), max(left, right)));
                vec3 amount = sqrt(clamp(min(lo, 1.0 - hi) / max(hi, vec3(1.0 / 256.0)), 0.0, 1.0));
                vec3 weight = amount * LOBE;
                color = vec4(clamp((c + weight * (up + down + left + right)) / (1.0 + 4.0 * weight), lo, hi), centre.a);
            }
            """;
    /** A larger picture made smaller: the mean of four samples spread over the pixel, so no texel of it is missed. */
    private static final String SHRINK = HEAD + """
            layout(location = 0) out vec4 color;
            void main() {
                vec2 x = dFdx(uv) * 0.25, y = dFdy(uv) * 0.25;
                color = 0.25 * (texture(InSampler, uv + x + y) + texture(InSampler, uv + x - y) + texture(InSampler, uv - x + y) + texture(InSampler, uv - x - y));
            }
            """;
    private static final String DEPTH = HEAD + """
            void main() {
                gl_FragDepth = texture(InSampler, uv).r;
            }
            """;

    private static PipelineCache compiled;
    private static final RenderPipeline smooth = pipeline("smooth").build(), shrink = pipeline("shrink").build();
    private static final RenderPipeline depth = base("depth").withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, true)).build();
    private static RenderPipeline sharp;
    private static float sharpFor = -1;
    private static long passes;
    private static String last = "";

    private Upscale() {
    }

    private static RenderPipeline.Builder base(String name) {
        return RenderPipeline.builder().withLocation(id(name)).withVertexShader(id("screen")).withFragmentShader(id(name))
                .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER).withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
    }

    private static RenderPipeline.Builder pipeline(String name) {
        return base(name).withColorTargetState(ColorTargetState.DEFAULT);
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath("antimatter", "scale/" + name);
    }

    private static final class Texts implements ShaderSource {
        @Override
        public String getShader(Identifier id, ShaderType type) {
            if (type == ShaderType.VERTEX) return VERTEX;
            return switch (id.getPath()) {
                case "scale/smooth" -> SMOOTH;
                case "scale/sharp" -> SHARP;
                case "scale/shrink" -> SHRINK;
                case "scale/depth" -> DEPTH;
                default -> null;
            };
        }

        @Override
        public CachedIncludeSource getInclude(Identifier id) {
            return null;
        }

        @Override
        public void close() {
        }
    }

    private static CompiledRenderPipeline compiled(RenderPipeline p, RenderPass pass) {
        if (compiled == null) compiled = new PipelineCache(RenderSystem.getPipelineBuilder(), new Texts());
        CompiledRenderPipeline c = compiled.get(p, pass.activeSubpass());
        if (c == null) throw new IllegalStateException("the pipeline " + p.getLocation() + " does not compile");
        return c;
    }

    /** All of {@code to} is written. */
    public static void color(RenderTarget from, RenderTarget to) {
        float s = from.width < to.width || from.height < to.height ? Sharpen.strength() : 0f;
        RenderPipeline p = from.width > to.width ? shrink : smooth;
        if (s > 0f) {
            if (s != sharpFor) {
                sharp = pipeline("sharp").withShaderDefine("LOBE", Sharpen.lobe(s)).build();
                sharpFor = s;
            }
            p = sharp;
        }
        RenderPassDescriptor.Builder d = RenderPassDescriptor.builder(() -> "World to window", RenderPassLayouts.COLOR_ONLY);
        d.withAttachmentDontLoad(to.getColorTextureView());
        draw(d.build(), p, from.getColorTextureView(), FilterMode.LINEAR);
        passes++;
        if (passes % 256 == 1) last = from.width + "x" + from.height + " to " + to.width + "x" + to.height;
    }

    static void depth(RenderTarget from, RenderTarget to) {
        RenderPassDescriptor.Builder d = RenderPassDescriptor.builder(() -> "World depth to window", RenderPassLayouts.DEPTH_ONLY);
        d.withAttachmentDontLoad(to.getDepthTextureView());
        draw(d.build(), depth, from.getDepthTextureView(), FilterMode.NEAREST);
    }

    private static void draw(RenderPassDescriptor to, RenderPipeline p, GpuTextureView from, FilterMode filter) {
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(to)) {
            pass.setPipeline(compiled(p, pass));
            pass.setUniform("InSampler", from, RenderSystem.getSamplerCache().getClampToEdge(filter));
            pass.draw(3, 1, 0, 0);
        }
    }

    static void close() {
        if (compiled != null) compiled.close();
        compiled = null;
    }

    static String line() {
        return passes == 0 ? ", no scaled frame yet" : String.format(Locale.ROOT, ", %d passes, last %s", passes, last);
    }
}
