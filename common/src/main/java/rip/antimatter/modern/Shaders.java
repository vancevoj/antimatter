package rip.antimatter.modern;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.TextureFilteringMethod;

import java.util.function.Supplier;

/**
 * Small changes to the game's own shader text while it is loaded. The picture stays the same: work whose result is
 * multiplied by zero is left out. Every change looks for the exact text it was written for; when that text is not there
 * (another version, a resource pack with shaders of its own) nothing is changed, and the log and /antimatter say so.
 */
public final class Shaders {
    private static String sampling = "not loaded yet", filter = "";

    /** Pictures of the interface are multiplied with their colour and nothing else (no resource pack changed the shader). */
    public static volatile boolean plainTint;

    private Shaders() {
    }

    /** A whole shader file, as text. */
    public static String file(String path, String text) {
        if (path.endsWith("shaders/core/position_tex_color.fsh")) plainTint = count(text, "texture(Sampler0, texCoord0) * vertexColor") == 1;
        if (path.endsWith(".vsh") && path.contains("shaders/core/")) return SkyLast.shader(path, text);
        return path.endsWith("shaders/core/terrain.fsh") ? oneFilter(text) : text;
    }

    /**
     * The land's shader holds two ways to read a texture and asks a setting which one to take, for every pixel. Graphics
     * cards make a program as wide as its heaviest part allows, also when that part never runs, so only the chosen way
     * is kept. The setting changes in Video Settings, which loads the shaders anew when it closes.
     */
    private static String oneFilter(String text) {
        String both = "(UseRgss == 1 ? sampleRGSS(Sampler0, texCoord0, 1.0f / TextureSize) : sampleNearest(Sampler0, texCoord0, 1.0f / TextureSize))";
        if (!Feature.QUICK_SAMPLING.on() || count(text, both) != 1) return text;
        boolean rgss = Minecraft.getInstance().options.textureFiltering().get() == TextureFilteringMethod.RGSS;
        filter = rgss ? ", only the RGSS filter" : ", only the plain filter";
        return text.replace(both, (rgss ? "sampleRGSS" : "sampleNearest") + "(Sampler0, texCoord0, 1.0f / TextureSize)");
    }

    /** An included shader file, as text. */
    public static String include(String path, String text) {
        if (!path.endsWith("texture_sampling.glsl") || !Feature.QUICK_SAMPLING.on()) return text;
        // The game reads nine texture samples for every pixel of land and blends one of them with the mean of the other
        // eight. Close by the blend is all the one, far away all the eight: then only those are read.
        String near = "float blendFactor = smoothstep(transitionStart, transitionEnd, maxTexelSize);\n", far = "    vec4 nearestColor = sampleNearest(source, uv, pixelSize, du, dv, texelScreenSize);\n";
        if (count(text, near) != 1 || count(text, far) != 1) {
            sampling = "the game's (its text is not the known one)";
            Log.warn("Shaders: texture_sampling.glsl is not the known text, so land is drawn with all nine texture samples per pixel");
            return text;
        }
        sampling = "short";
        return slopes(text).replace(near, near + "    if (blendFactor <= 0.0) {\n        return sampleNearest(source, uv, pixelSize, du, dv, texelScreenSize);\n    }\n")
                .replace(far, "    if (blendFactor >= 1.0) {\n        return rgssColor;\n    }\n" + far);
    }

    private static volatile boolean entityOffset, textOffset, itemOffset;

    /** A shader file, as text. */
    public static String source(net.minecraft.resources.Identifier id, String text) {
        boolean entity = id.getPath().equals("shaders/core/entity.vsh"), letters = id.getPath().equals("shaders/core/text.vsh"), item = id.getPath().equals("shaders/core/item.vsh");
        if (!entity && !letters && !item || !id.getNamespace().equals("minecraft")) return text;
        // The uniform block has a place for an offset that these three do not read (it is zero for everything the game
        // draws with them). With it, vertices can stay on the graphics card while the camera moves (Resting).
        String declared = "in vec3 Position;", main = "void main() {";
        boolean fits = count(text, declared) == 1 && count(text, main) == 1 && text.contains("<minecraft:dynamictransforms.glsl>") && !text.contains("ModelOffset");
        if (entity) entityOffset = fits;
        else if (letters) textOffset = fits;
        else itemOffset = fits;
        if (!fits) {
            Log.warn("Shaders: " + id + " is not the known text, so its things are written anew in every frame");
            return text;
        }
        int at = text.indexOf(main) + main.length();
        return text.substring(0, at) + "\n    vec3 placed = Position + ModelOffset;" + text.substring(at).replaceAll("\\bPosition\\b", "placed");
    }

    /** Items can be drawn from an offset. */
    public static boolean itemOffset() {
        return itemOffset;
    }

    /** Entities and text can be drawn from an offset. */
    public static boolean offsets() {
        return entityOffset && textOffset;
    }

    /** Both filters also with the slope of the texture given by the caller: a texture that starts again within a face has none of its own there. */
    private static String slopes(String text) {
        String own = "vec4 sampleRGSS(sampler2D source, vec2 uv, vec2 pixelSize) {\n    vec2 du = dFdx(uv);\n    vec2 dv = dFdy(uv);\n";
        int end = text.lastIndexOf("#endif");
        twice = count(text, own) == 1 && end > text.indexOf(own);
        if (!twice) return text;
        return (text.substring(0, end) + """
                vec4 sampleRGSS(sampler2D source, vec2 uv, vec2 pixelSize) {
                    return sampleRGSS(source, uv, pixelSize, dFdx(uv), dFdy(uv));
                }

                vec4 sampleNearest(sampler2D source, vec2 uv, vec2 pixelSize, vec2 du, vec2 dv) {
                    return sampleNearest(source, uv, pixelSize, du, dv, sqrt(du * du + dv * dv));
                }

                """ + text.substring(end)).replace(own, "vec4 sampleRGSS(sampler2D source, vec2 uv, vec2 pixelSize, vec2 du, vec2 dv) {\n");
    }

    private static boolean twice;

    private static final String MAIN = "void main() {\n";
    private static final String UV = "    texCoord0 = UV0;\n";
    private static final String LIGHT = "sample_lightmap(Sampler2, UV2)";
    private static final String FOG = "apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance,";
    private static final String FADE = "color, chunkVisibility);";

    /** The inputs must be paired. A resource pack with a different vertex or fragment program keeps ordinary quads. */
    public static String core(String path, boolean vertex, String text, Supplier<String> other) {
        if (!path.equals("core/terrain")) return text;
        if (!Feature.WATER_SHEETS.on() || !Feature.QUICK_SAMPLING.on() || !twice || text == null) {
            WaterSheets.shader = false;
            return text;
        }
        String partner = other.get(), v = vertex ? text : partner, f = vertex ? partner : text;
        String filter = "sampleNearest(Sampler0, texCoord0, 1.0f / TextureSize)";
        if (f != null && count(f, filter) == 0) filter = filter.replace("Nearest", "RGSS");
        String sample = "    vec4 color = " + filter + " * vertexColor;";
        boolean known = v != null && f != null && count(v, MAIN) == 1 && count(v, UV) == 1 && count(v, LIGHT) == 1
                && count(v, "    vec3 pos = Position + ") == 1 && count(v, "layout(location = 4) out float chunkVisibility;") == 1
                && count(f, MAIN) == 1 && count(f, sample) == 1 && count(f, FOG) == 1 && count(f, FADE) == 1
                && count(f, "vec4 calculateFinalColor(vec4 color)") == 1;
        WaterSheets.shader = known;
        if (!known) return text;
        if (vertex) {
            return text.replace(MAIN, """
                    layout(location = 5) flat out vec4 amTile;
                    layout(location = 6) out vec4 amEye;
                    void main() {
                        bool amSheet = all(lessThan(UV0, vec2(0.0))) && all(equal(UV2 & 49152, ivec2(49152)));
                    """).replace(LIGHT, "sample_lightmap(Sampler2, amSheet ? UV2 & 255 : UV2)").replace(UV, """
                        amTile = vec4(0.0);
                        amEye = vec4(pos, ChunkVisibility);
                        texCoord0 = UV0;
                        if (amSheet) {
                            ivec2 data = floatBitsToInt(-UV0) - 8388608;
                            ivec2 extent = ((data >> 20) | (((UV2 >> 8) & 63) << 10)) + 1;
                            amTile = vec4(data & 1048575, extent) / 1048576.0;
                            texCoord0 = amTile.xy + Position.xz * amTile.zw;
                        }
                    """);
        }
        String given = filter.replace("texCoord0, 1.0f / TextureSize)", "amUv, 1.0f / TextureSize, amDu, amDv)");
        return text.replace("vec4 calculateFinalColor(vec4 color)", """
                layout(location = 5) flat in vec4 amTile;
                layout(location = 6) in vec4 amEye;
                float amSpherical, amCylindrical, amVisibility;
                vec4 calculateFinalColor(vec4 color)""")
                .replace(FOG, "apply_fog(color, amSpherical, amCylindrical,").replace(FADE, "color, amVisibility);")
                .replace(sample, """
                        vec2 amUv = texCoord0, amDu = dFdx(texCoord0), amDv = dFdy(texCoord0);
                        amSpherical = sphericalVertexDistance;
                        amCylindrical = cylindricalVertexDistance;
                        amVisibility = chunkVisibility;
                        if (amTile.z != 0.0) {
                            amUv = amTile.xy + mod(texCoord0 - amTile.xy, amTile.zw);
                            amSpherical = fog_spherical_distance(amEye.xyz);
                            amCylindrical = fog_cylindrical_distance(amEye.xyz);
                            amVisibility = mix(1.0, amEye.w, clamp((amSpherical - 16.0) / 16.0, 0.0, 1.0));
                        }
                        vec4 color = SAMPLE * vertexColor;""".replace("SAMPLE", given));
    }

    static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
        return n;
    }

    public static String stats() {
        return "Shaders: offset for entities " + (offsets() && itemOffset ? "yes" : "no") + ", texture sampling " + sampling + filter;
    }
}
