package rip.antimatter.scale;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.resources.Identifier;

import java.util.Locale;
import java.util.OptionalDouble;
import java.util.OptionalInt;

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

    private static final RenderPipeline smooth = pipeline("smooth").build(), shrink = pipeline("shrink").build();
    private static final RenderPipeline depth = base("depth").withColorWrite(false).withDepthWrite(true).withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST).build();
    private static RenderPipeline sharp;
    private static float sharpFor = -1;
    private static long passes;
    private static String last = "";

    private Upscale() {
    }

    private static RenderPipeline.Builder base(String name) {
        return RenderPipeline.builder().withLocation(id(name)).withVertexShader(id("screen")).withFragmentShader(id(name))
                .withSampler("InSampler").withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES).withCull(false).withoutBlend().withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST);
    }

    private static RenderPipeline.Builder pipeline(String name) {
        return base(name).withDepthWrite(false);
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath("antimatter", "scale/" + name);
    }

    private static final class Texts implements ShaderSource {
        @Override
        public String get(Identifier id, ShaderType type) {
            if (type == ShaderType.VERTEX) return Own.gl(VERTEX);
            return switch (id.getPath()) {
                case "scale/smooth" -> SMOOTH;
                case "scale/sharp" -> SHARP;
                case "scale/shrink" -> SHRINK;
                case "scale/depth" -> DEPTH;
                default -> null;
            };
        }
    }

    private static final Texts TEXTS = new Texts();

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
        draw("World to window", to, false, p, from.getColorTextureView(), FilterMode.LINEAR);
        passes++;
        if (passes % 256 == 1) last = from.width + "x" + from.height + " to " + to.width + "x" + to.height;
    }

    static void depth(RenderTarget from, RenderTarget to) {
        draw("World depth to window", to, true, depth, from.getDepthTextureView(), FilterMode.NEAREST);
    }

    private static void draw(String name, RenderTarget to, boolean deep, RenderPipeline p, GpuTextureView from, FilterMode filter) {
        Own.ready(p, TEXTS);
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> name, to.getColorTextureView(), OptionalInt.empty(), deep ? to.getDepthTextureView() : null, deep ? OptionalDouble.of(1) : OptionalDouble.empty())) {
            pass.setPipeline(p);
            pass.bindTexture("InSampler", from, RenderSystem.getSamplerCache().getClampToEdge(filter));
            pass.draw(0, 3);
        }
    }

    static String line() {
        return passes == 0 ? ", no scaled frame yet" : String.format(Locale.ROOT, ", %d passes, last %s", passes, last);
    }
}
