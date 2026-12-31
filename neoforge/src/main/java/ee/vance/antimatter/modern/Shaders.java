package ee.vance.antimatter.modern;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.TextureFilteringMethod;

import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
        if (path.endsWith("shaders/core/terrain.vsh")) return Direct.shader(text);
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
        if (path.endsWith("chunksection.glsl")) return PlainDraws.include(text);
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

    private static final String[] VALUES = {
            "layout(location = 0) out float sphericalVertexDistance;\n", "layout(location = 1) out float cylindricalVertexDistance;\n", "layout(location = 2) out vec4 vertexColor;\n",
            "layout(location = 3) out vec2 texCoord0;\n", "layout(location = 4) out float chunkVisibility;\n"};
    /** The last line of the corners' program. */
    private static final Pattern LAST = Pattern.compile("    chunkVisibility = [^;\n]*;\n}\n");
    private static final String CORNER = "    float uv0V = uintBitsToFloat(texelFetch(vertexBuffer, bakedQuadBufferIndex + 1).r);\n";
    private static final Pattern VISIBLE = Pattern.compile("    chunkVisibility = mix\\(1\\.0, \\w+, "), COLOR = Pattern.compile("void main\\(\\) \\{\n    vec4 color = ([^;]+) \\* vertexColor;\n");
    /** The texture filters can be asked with the texture's slope given (texture_sampling.glsl). */
    private static boolean twice;
    private static String values = "not loaded yet";

    /**
     * The shaders of land hand nine numbers from the corners to the pixels in five parcels, most of them nearly empty.
     * Every parcel costs for every triangle, and land is mostly small triangles: here they travel in two. Same numbers.
     * (The tenth, the colour's alpha, is always one: it is the light table's.)
     */
    public static String core(String path, boolean vertex, String text, Supplier<String> other) {
        if (!path.equals("core/terrain")) return text;
        if (!Feature.QUICK_SAMPLING.on() || text == null) {
            WaterSheets.shader = false;
            return text;
        }
        String partner = other.get(), v = vertex ? text : partner, f = vertex ? partner : text;
        boolean known = v != null && f != null && LAST.matcher(v).results().count() == 1 && count(v, "void main() {\n") == 1;
        for (String s : VALUES) known &= known && count(v, s) == 1 && count(f, s.replace(" out ", " in ")) == 1;
        known &= known && count(f, "layout(location") == 6 && count(v, "layout(location") == 8 && VISIBLE.matcher(v).find()
                && count(v, CORNER) == 1 && count(v, "struct VertexData {\n") == 1 && COLOR.matcher(f).results().count() == 1 && twice;
        WaterSheets.shader = known;
        if (!known) {
            values = "the game's (its text is not the known one)";
            return text;
        }
        values = "three parcels";
        if (vertex) {
            for (String s : VALUES) text = text.replace(s, s.substring(s.indexOf("out ") + 4));
            return text.replace("float sphericalVertexDistance;\n", "layout(location = 0) out vec4 antimatterA;\nlayout(location = 1) out vec4 antimatterB;\nlayout(location = 2) out float antimatterC;\n#ifdef ANTIMATTER_SHEETS\nlayout(location = 2) flat out vec4 antimatterRect;\nlayout(location = 3) out vec4 antimatterEye;\n#endif\nfloat sphericalVertexDistance;\n")
                    .replace(CORNER, "    uvec4 antimatterMore = texelFetch(vertexBuffer, bakedQuadBufferIndex + 1);\n    antimatterMark = antimatterMore;\n    float uv0V = uintBitsToFloat(antimatterMore.r);\n")
                    .replace("struct VertexData {\n", "uvec4 antimatterMark;\n\nstruct VertexData {\n")
                    .replaceFirst("(    chunkVisibility = mix\\(1\\.0, (\\w+), [^;\n]*;\n)}\n", """
                            $1#ifdef ANTIMATTER_SHEETS
                                antimatterRect = vec4(0.0);
                                antimatterEye = vec4(pos, $2);
                                if ((antimatterMark.w >> 16) == MARKu) {
                                    vec2 one = uintBitsToFloat(antimatterMark.yz);
                                    antimatterRect = vec4(texCoord0, one);
                                    texCoord0 += vec2(antimatterMark.w & 255u, (antimatterMark.w >> 8) & 255u) * one;
                                }
                            #endif
                            """.replace("MARK", "" + WaterSheets.MARK) + "    antimatterA = vec4(texCoord0, sphericalVertexDistance, cylindricalVertexDistance);\n    antimatterB = vertexColor;\n    antimatterC = chunkVisibility;\n}\n");
        }
        for (String s : VALUES) text = text.replace(s.replace(" out ", " in "), "");
        Matcher m = COLOR.matcher(text);
        m.find();
        String filter = m.group(1), given = filter.replace("texCoord0, 1.0f / TextureSize)", "antimatterUv, 1.0f / TextureSize, antimatterDu, antimatterDv)");
        // A joined face (WaterSheets): the texture starts again at every block, distances are those of the pixel and not a mean of four far corners.
        text = m.replaceFirst(Matcher.quoteReplacement("""
                void main() {
                #ifdef ANTIMATTER_SHEETS
                    antimatterSpherical = antimatterA.z;
                    antimatterCylindrical = antimatterA.w;
                    antimatterVisible = antimatterB.a;
                    vec2 antimatterUv = texCoord0, antimatterDu = dFdx(texCoord0), antimatterDv = dFdy(texCoord0);
                    if (antimatterRect.z != 0.0) {
                        antimatterUv = antimatterRect.xy + mod(texCoord0 - antimatterRect.xy, antimatterRect.zw);
                        antimatterSpherical = fog_spherical_distance(antimatterEye.xyz);
                        antimatterCylindrical = fog_cylindrical_distance(antimatterEye.xyz);
                        antimatterVisible = mix(1.0, antimatterEye.w, clamp((antimatterSpherical - 16.0) / 16.0, 0.0, 1.0));
                    }
                    vec4 color = GIVEN * vertexColor;
                #else
                    vec4 color = FILTER * vertexColor;
                #endif
                """.replace("GIVEN", given).replace("FILTER", filter)));
        return text.replace("const float ENVIRONMENTAL_BACKGROUND_BLEND_START", """
                layout(location = 0) in vec4 antimatterA;
                layout(location = 1) in vec4 antimatterB;
                layout(location = 2) in float antimatterC;
                #define texCoord0 antimatterA.xy
                #define vertexColor antimatterB
                #ifdef ANTIMATTER_SHEETS
                layout(location = 2) flat in vec4 antimatterRect;
                layout(location = 3) in vec4 antimatterEye;
                float antimatterSpherical, antimatterCylindrical, antimatterVisible;
                #define sphericalVertexDistance antimatterSpherical
                #define cylindricalVertexDistance antimatterCylindrical
                #define chunkVisibility antimatterVisible
                #else
                #define sphericalVertexDistance antimatterA.z
                #define cylindricalVertexDistance antimatterA.w
                #define chunkVisibility antimatterC
                #endif
                const float ENVIRONMENTAL_BACKGROUND_BLEND_START""");
    }

    static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
        return n;
    }

    public static String stats() {
        return "Shaders: offset for entities " + (offsets() && itemOffset ? "yes" : "no") + ", texture sampling " + sampling + filter + "; numbers from corners to pixels " + values;
    }
}
