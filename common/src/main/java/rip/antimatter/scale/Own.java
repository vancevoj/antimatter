package rip.antimatter.scale;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Programs of Antimatter on the graphics device of Minecraft 1.21.11. Their texts are files of our own: no resource pack can replace them. The device forgets
 * all programs when the resources are loaded again, so it is told where the texts are before every use; that costs nothing while it still has them.
 */
public final class Own {
    private Own() {
    }

    /** In front of every pass that uses it. */
    public static RenderPipeline ready(RenderPipeline p, ShaderSource texts) {
        if (!RenderSystem.getDevice().precompilePipeline(p, texts).isValid()) throw new IllegalStateException("the pipeline " + p.getLocation() + " does not compile");
        return p;
    }

    /** A text of assets/antimatter/shaders/gpu, in the words OpenGL has for it. */
    public static String text(String name, ShaderType type) {
        String file = "/assets/antimatter/shaders/gpu/" + name + (type == ShaderType.VERTEX ? ".vsh" : ".fsh");
        try (InputStream in = Own.class.getResourceAsStream(file)) {
            if (in == null) throw new IllegalStateException(file + " is missing");
            return gl(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(file, e);
        }
    }

    /** The corners have another name for their number, and a list of pairs of whole numbers is read as eight bytes: this version of Minecraft has no other form for such lists. */
    public static String gl(String text) {
        return text.replace("gl_VertexIndex", "gl_VertexID").replace("uniform usamplerBuffer LandSlots;", """
                uniform samplerBuffer LandSlots;
                uint landWord(int at) {
                    uvec4 b = uvec4(texelFetch(LandSlots, at) * 255.0 + 0.5);
                    return b.x | (b.y << 8u) | (b.z << 16u) | (b.w << 24u);
                }
                uvec2 landPair(int at) {
                    return uvec2(landWord(at * 2), landWord(at * 2 + 1));
                }
                """).replaceAll("texelFetch\\(LandSlots, (.+?)\\)\\.xy", "landPair($1)");
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("antimatter", path);
    }
}
