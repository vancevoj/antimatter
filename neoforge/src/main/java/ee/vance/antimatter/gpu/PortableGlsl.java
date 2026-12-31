package ee.vance.antimatter.gpu;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The portable GLSL dialect every Antimatter shader is written in, its rule check, and its
 * translation to the GL of 1.21.1. Pure Java: used by the GL backend at load time and by the build's shader check.
 *
 * <p>The dialect is exactly what Minecraft 26.x feeds to its shaderc (GLSL to SPIR-V for Vulkan) compiler:
 * {@code #version 330}, {@code #extension GL_ARB_separate_shader_objects : require}, every stage input and output
 * with {@code layout(location = N)}, uniforms only in {@code layout(std140)} blocks or as opaque samplers, no binding
 * numbers in the source (the pipeline names them), Vulkan built-in names ({@code gl_VertexIndex}), no deprecated
 * built-ins. One declaration per line, so the check and the translation stay simple and exact.
 */
public final class PortableGlsl {
    public enum Stage {
        VERTEX(".vsh"),
        FRAGMENT(".fsh"),
        /** GL 4.3 only: renderpearl 26.4 has no compute stage. */
        COMPUTE(".csh");

        public final String extension;

        Stage(String extension) {
            this.extension = extension;
        }

        public static Stage of(String file) {
            for (Stage s : values()) {
                if (file.endsWith(s.extension)) {
                    return s;
                }
            }
            return null;
        }
    }

    /** One stage input or output: {@code layout(location = N) [flat] in|out type name;}. */
    public record Io(int location, String qualifier, boolean in, String type, String name, int line) {
    }

    public static final String VERSION = "#version 330";
    public static final String SSO = "#extension GL_ARB_separate_shader_objects : require";

    private static final Pattern IO = Pattern.compile(
            "^\\s*layout\\s*\\(\\s*location\\s*=\\s*(\\d+)\\s*\\)\\s*((?:flat|smooth|noperspective)\\s+)?(in|out)\\s+(\\w+)\\s+(\\w+)\\s*;\\s*(//.*)?$");
    private static final Pattern BARE_IO = Pattern.compile(
            "^\\s*((?:flat|smooth|noperspective|centroid)\\s+)*(in|out|inout)\\s+\\w+\\s+\\w+");
    private static final Pattern LAYOUT_BINDING = Pattern.compile("layout\\s*\\([^)]*\\b(binding|set|push_constant)\\b");
    private static final Pattern LOOSE_UNIFORM = Pattern.compile("^\\s*uniform\\s+(\\w+)\\s+\\w+");
    private static final Pattern BLOCK = Pattern.compile("^\\s*(layout\\s*\\(([^)]*)\\)\\s*)?uniform\\s+\\w+\\s*(\\{.*)?$");
    private static final Pattern STORAGE = Pattern.compile("\\bbuffer\\s+\\w+\\s*(\\{|$)");
    private static final Pattern WORD_VERTEX_INDEX = Pattern.compile("\\bgl_VertexIndex\\b");
    private static final Pattern WORD_INSTANCE_INDEX = Pattern.compile("\\bgl_InstanceIndex\\b");
    private static final String[] FORBIDDEN = {
            "gl_FragColor", "gl_FragData", "attribute", "varying", "texture2D", "texture2DLod", "texture3D", "textureCube",
            "shadow2D", "gl_ModelViewMatrix", "gl_ProjectionMatrix", "gl_ModelViewProjectionMatrix", "gl_NormalMatrix",
            "gl_TextureMatrix", "gl_Vertex", "gl_Normal", "gl_Color", "gl_SecondaryColor", "gl_TexCoord", "gl_FrontColor",
            "gl_BackColor", "gl_FogCoord", "gl_FogFragCoord", "gl_ClipVertex", "ftransform", "gl_VertexID", "gl_InstanceID",
            "subpassInput", "gl_LightSource", "gl_Fog"};
    private static final Pattern FORBIDDEN_WORDS;

    static {
        StringBuilder sb = new StringBuilder("\\b(");
        for (int i = 0; i < FORBIDDEN.length; i++) {
            sb.append(i == 0 ? "" : "|").append(FORBIDDEN[i]);
        }
        sb.append("|gl_MultiTexCoord\\d)\\b");
        FORBIDDEN_WORDS = Pattern.compile(sb.toString());
    }

    private PortableGlsl() {
    }

    /** Source with comments blanked out (same line count), for the checks. */
    static String[] codeLines(String src) {
        StringBuilder out = new StringBuilder(src.length());
        boolean block = false;
        for (int i = 0; i < src.length(); i++) {
            char c = src.charAt(i);
            char n = i + 1 < src.length() ? src.charAt(i + 1) : 0;
            if (block) {
                if (c == '*' && n == '/') {
                    block = false;
                    i++;
                    out.append("  ");
                } else {
                    out.append(c == '\n' ? '\n' : ' ');
                }
            } else if (c == '/' && n == '*') {
                block = true;
                i++;
                out.append("  ");
            } else if (c == '/' && n == '/') {
                while (i < src.length() && src.charAt(i) != '\n') {
                    i++;
                }
                if (i < src.length()) {
                    out.append('\n');
                }
            } else {
                out.append(c);
            }
        }
        return out.toString().split("\n", -1);
    }

    /** Stage inputs and outputs of a shader, in source order. */
    public static List<Io> io(String src) {
        List<Io> io = new ArrayList<>();
        String[] lines = codeLines(src);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = IO.matcher(lines[i]);
            if (m.matches()) {
                io.add(new Io(Integer.parseInt(m.group(1)), m.group(2) == null ? "" : m.group(2).trim(), m.group(3).equals("in"),
                        m.group(4), m.group(5), i + 1));
            }
        }
        return io;
    }

    /** Rule violations of one shader file ("file:line: what"); empty when portable. */
    public static List<String> check(String file, Stage stage, String src) {
        List<String> p = new ArrayList<>();
        String[] lines = codeLines(src);
        int firstDirective = -1;
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isBlank()) {
                firstDirective = i;
                break;
            }
        }
        if (stage == Stage.COMPUTE) {
            if (firstDirective < 0 || !lines[firstDirective].strip().equals("#version 430")) {
                p.add(file + ":1: compute shaders start with #version 430");
            }
        } else {
            if (firstDirective < 0 || !lines[firstDirective].strip().equals(VERSION)) {
                p.add(file + ":1: must start with " + VERSION + " (what 26.x compiles for Vulkan and GL alike)");
            }
            int next = -1;
            for (int i = firstDirective + 1; i < lines.length && firstDirective >= 0; i++) {
                if (!lines[i].isBlank()) {
                    next = i;
                    break;
                }
            }
            if (next < 0 || !lines[next].strip().equals(SSO)) {
                p.add(file + ":2: second line must be " + SSO + " (explicit varying locations)");
            }
        }
        Map<String, Integer> inLoc = new HashMap<>();
        Map<String, Integer> outLoc = new HashMap<>();
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            String at = file + ":" + (i + 1) + ": ";
            String s = l.strip();
            if (s.startsWith("#extension") && !s.equals(SSO)) {
                p.add(at + "no extensions besides " + SSO + " (not portable)");
            }
            if (s.startsWith("#include")) {
                p.add(at + "#include is not supported by the GL translation yet");
            }
            if (s.startsWith("#version") && i != firstDirective) {
                p.add(at + "second #version");
            }
            Matcher io = IO.matcher(l);
            if (io.matches()) {
                Map<String, Integer> seen = io.group(3).equals("in") ? inLoc : outLoc;
                String key = io.group(1);
                if (seen.containsKey(key)) {
                    p.add(at + io.group(3) + " location " + key + " used twice");
                }
                seen.put(key, i);
            } else if (BARE_IO.matcher(l).find() && stage != Stage.COMPUTE) {
                p.add(at + "stage input/output without layout(location = N), or not one declaration per line");
            }
            if (LAYOUT_BINDING.matcher(l).find()) {
                p.add(at + "no binding/set/push_constant in the shader: declare uniforms by name in the PipelineDesc");
            }
            Matcher lu = LOOSE_UNIFORM.matcher(l);
            if (lu.find()) {
                String type = lu.group(1);
                if (!type.startsWith("sampler") && !type.startsWith("isampler") && !type.startsWith("usampler")) {
                    p.add(at + "loose uniform '" + type + "': put it in a layout(std140) uniform block (Vulkan has no loose uniforms)");
                }
            }
            Matcher b = BLOCK.matcher(l);
            if (b.matches() && (b.group(2) == null || !b.group(2).replace(" ", "").equals("std140"))) {
                p.add(at + "uniform blocks are layout(std140)");
            }
            if (stage != Stage.COMPUTE && STORAGE.matcher(l).find()) {
                p.add(at + "storage buffers only in compute shaders (renderpearl 26.4 has none in draws)");
            }
            Matcher f = FORBIDDEN_WORDS.matcher(l);
            while (f.find()) {
                p.add(at + "'" + f.group(1) + "' is deprecated or not in Vulkan GLSL"
                        + (f.group(1).equals("gl_VertexID") ? " (use gl_VertexIndex)" : f.group(1).equals("gl_InstanceID") ? " (use gl_InstanceIndex)" : ""));
            }
        }
        return p;
    }

    /** Vertex outputs and fragment inputs must agree on location, name, type and qualifier (Vulkan matches by location, GL by name). */
    public static List<String> checkPair(String vsFile, String vs, String fsFile, String fs) {
        List<String> p = new ArrayList<>();
        Map<String, Io> outs = new HashMap<>();
        for (Io o : io(vs)) {
            if (!o.in()) {
                outs.put(o.name(), o);
            }
        }
        for (Io i : io(fs)) {
            if (!i.in()) {
                continue;
            }
            Io o = outs.remove(i.name());
            if (o == null) {
                p.add(fsFile + ":" + i.line() + ": input '" + i.name() + "' has no vertex output of the same name in " + vsFile);
            } else if (o.location() != i.location() || !o.type().equals(i.type()) || !o.qualifier().equals(i.qualifier())) {
                p.add(fsFile + ":" + i.line() + ": input '" + i.name() + "' differs from " + vsFile + ":" + o.line()
                        + " (location, type and qualifier must match)");
            }
        }
        for (Io o : outs.values()) {
            p.add(vsFile + ":" + o.line() + ": output '" + o.name() + "' is not read by " + fsFile + " (keep stages paired exactly)");
        }
        return p;
    }

    /**
     * Translates a portable shader for vanilla 1.21.1's GL context: GLSL 3.30 core when the driver has it, else 1.50;
     * location qualifiers removed (the backend binds attribute and fragment output locations by name before linking,
     * varyings link by name, which the pair rule makes equal to linking by location); Vulkan built-in names mapped to
     * GL's. Line count is kept, so driver error lines match the file. {@code io} receives the stage interface.
     */
    public static String toGl(String src, Stage stage, boolean glsl330, List<Io> ioOut) {
        String[] lines = src.split("\n", -1);
        String[] code = codeLines(src);
        StringBuilder sb = new StringBuilder(src.length() + 16);
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            String c = i < code.length ? code[i] : "";
            String s = c.strip();
            if (stage != Stage.COMPUTE && s.equals(VERSION)) {
                l = glsl330 ? "#version 330 core" : "#version 150";
            } else if (s.equals(SSO)) {
                l = "";
            } else {
                Matcher m = IO.matcher(c);
                if (m.matches()) {
                    ioOut.add(new Io(Integer.parseInt(m.group(1)), m.group(2) == null ? "" : m.group(2).trim(),
                            m.group(3).equals("in"), m.group(4), m.group(5), i + 1));
                    l = (m.group(2) == null ? "" : m.group(2)) + m.group(3) + " " + m.group(4) + " " + m.group(5) + ";";
                }
                l = WORD_VERTEX_INDEX.matcher(l).replaceAll("gl_VertexID");
                l = WORD_INSTANCE_INDEX.matcher(l).replaceAll("gl_InstanceID");
            }
            sb.append(l);
            if (i + 1 < lines.length) {
                sb.append('\n');
            }
        }
        return sb.toString();
    }
}
