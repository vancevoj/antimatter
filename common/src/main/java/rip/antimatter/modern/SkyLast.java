package rip.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import rip.antimatter.api.ShaderBridge;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Log;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.TreeSet;

/**
 * In 26.3 the sky is a separate pass before the land. Where the game has depth from opaque land, move the
 * sky into the main pass just before transparency and let the depth test skip hidden pixels. The corners are
 * put to the far end of the depth range, so the graphics card can leave out covered blocks of pixels at once.
 */
public final class SkyLast {
    /** Set in the sky's pipelines: the corners go to the far end. */
    public static final String FAR = "ANTIMATTER_FAR";
    /** 1/4096: the sky's nearest point in the picture is a few blocks away, so it lies where land would be after several thousand blocks. */
    private static final String TRACE = "0.000244140625";
    private static final Set<String> FILES = Set.of("sky", "position_color", "position_tex", "position_tex_color", "stars");
    private static final Set<String> READY = new TreeSet<>();
    private static long frames;
    private static final Map<RenderPipeline, RenderPipeline> variants = new IdentityHashMap<>();
    public static RenderPass main;

    /** Keep every state from the game except the position of the sky and its depth test. */
    private static final class Far extends RenderPipeline {
        Far(RenderPipeline p) {
            super(Identifier.fromNamespaceAndPath("antimatter", "far/" + p.getLocation().getPath()), p.getShaders(),
                    p.getShaderDefines().withOverrides(ShaderDefines.builder().define(FAR).build()),
                    p.getBindGroupLayouts(), p.getColorTargetStates().toArray(ColorTargetState[]::new),
                    new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false), p.getPolygonMode(), p.isCull(),
                    p.getVertexFormatBindings().toArray(VertexFormat[]::new), p.getPrimitiveTopology(),
                    p.pushConstantSize(), p.getSortKey());
        }
    }

    public static void register(UnaryOperator<RenderPipeline> register) {
        if (!Feature.SKY_LAST.on()) return;
        for (RenderPipeline p : new RenderPipeline[] {RenderPipelines.SKY, RenderPipelines.STARS, RenderPipelines.CELESTIAL,
                RenderPipelines.SUNRISE_SUNSET, RenderPipelines.END_SKY}) variants.put(p, register.apply(new Far(p)));
    }

    public static RenderPipeline pipeline(RenderPipeline p) {
        return main == null ? p : variants.getOrDefault(p, p);
    }

    public static void draw(RenderPass pass, Runnable sky) {
        var fog = RenderSystem.getShaderFog();
        main = pass;
        try {
            sky.run();
        } finally {
            main = null;
            RenderSystem.setShaderFog(fog);
            RenderSystem.bindDefaultUniforms(pass);
        }
    }

    private SkyLast() {
    }

    /** One of the sky's vertex shaders, able to put its corners at the far end; or the same text for any other file. */
    static synchronized String shader(String path, String text) {
        String name = path.substring(path.lastIndexOf('/') + 1, path.length() - 4);
        if (!FILES.contains(name)) return text;
        int end = text.lastIndexOf('}');
        if (Shaders.count(text, "void main() {") != 1 || Shaders.count(text, "gl_Position = ") != 1 || end < 0 || !text.substring(end + 1).isBlank()) {
            READY.remove(name);
            Log.warn("Sky after land: " + name + ".vsh is not the known text, so the sky is drawn first as in the game");
            return text;
        }
        READY.add(name);
        // The shapes of the sky keep a trace of their own depth: the near and the far edge of the view cut them as before (a corner
        // straight above the eye has w = 0 when the player looks level, and nothing may be drawn from it), and it is still behind all land.
        String zero = "gl_Position.z * " + TRACE, one = "(gl_Position.z + gl_Position.w) * " + TRACE + " - gl_Position.w";
        return text.substring(0, end) + "#ifdef " + FAR + "\n#ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE\n    gl_Position.z = " + zero + ";\n#else\n    gl_Position.z = " + one + "; // OpenGL without clip control (macOS): depth goes from -1 to 1\n#endif\n#endif\n" + text.substring(end);
    }

    /** Whether the sky of this frame may wait for the land. */
    public static boolean on() {
        if (!Feature.SKY_LAST.on() || ShaderBridge.packActive() || READY.size() != FILES.size() || variants.size() != 5) return false;
        for (RenderPipeline p : variants.values()) if (RenderSystem.getCompiledPipelineNullable(p) == null) return false;
        frames++;
        return true;
    }

    public static String stats() {
        return "Sky after land: " + (Feature.SKY_LAST.on() ? frames + " frames" + (READY.size() == FILES.size() ? "" : ", " + READY.size() + " of " + FILES.size() + " shaders known") : "off");
    }
}
