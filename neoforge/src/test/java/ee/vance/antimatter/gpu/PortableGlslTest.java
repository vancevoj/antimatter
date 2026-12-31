package ee.vance.antimatter.gpu;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The shader portability rules, enforced on every build: the rules, the GL translation, and the legacy inventory.
 */
class PortableGlslTest {
    private static final Path SRC = Path.of("src");
    private static final Path PORTABLE = SRC.resolve("main/resources/assets/antimatter/shaders/gpu");

    /**
     * Shaders written before the convention. This list may only shrink: a new shader anywhere else fails the build.
     */
    private static final Set<String> LEGACY = Set.of(
            // Frame generation: to move onto the portable dialect next.
            "main/java/ee/vance/antimatter/fg/FgGl.java",
            // Terrain multi-draw shaders are built from the source the driver compiled for vanilla's program (so mods
            // that rewrite chunk shaders, such as Sable through Veil, keep their edits): GL by nature, ported with terrain.
            "main/java/ee/vance/antimatter/terrain/TerrainShaders.java",
            // Map atlas: a vanilla core shader pair (resource pack overridable), ported with the GUI work.
            "main/resources/assets/antimatter/shaders/core/map_array.fsh",
            "main/resources/assets/antimatter/shaders/core/map_array.vsh",
            "main/resources/assets/antimatter/shaders/fg/common.glsl",
            "main/resources/assets/antimatter/shaders/fg/reproject.glsl",
            "main/java/ee/vance/antimatter/drc/SelfTest.java",
            "main/java/ee/vance/antimatter/drc/Warp.java",
            "main/java/ee/vance/antimatter/keyframe/Blender.java",
            "main/java/ee/vance/antimatter/terrain/Occlusion.java",
            "main/java/ee/vance/antimatter/terrain/QueryOcclusion.java",
            "main/resources/assets/antimatter/shaders/core/gui_icon.vsh",
            "main/resources/assets/antimatter/shaders/core/gui_icon.fsh",
            "early/java/ee/vance/antimatter/early/Replayer.java");

    @Test
    void portableShadersFollowTheRules() throws IOException {
        List<String> problems = new ArrayList<>();
        int n = 0;
        try (Stream<Path> s = Files.list(PORTABLE)) {
            for (Path p : s.sorted().toList()) {
                String name = p.getFileName().toString();
                PortableGlsl.Stage stage = PortableGlsl.Stage.of(name);
                if (stage == null) {
                    continue;
                }
                n++;
                String src = Files.readString(p);
                problems.addAll(PortableGlsl.check(name, stage, src));
                if (stage == PortableGlsl.Stage.VERTEX) {
                    Path fs = p.resolveSibling(name.replace(".vsh", ".fsh"));
                    if (Files.exists(fs)) {
                        problems.addAll(PortableGlsl.checkPair(name, src, fs.getFileName().toString(), Files.readString(fs)));
                    }
                }
            }
        }
        assertTrue(n > 0, "no portable shaders found");
        assertEquals(List.of(), problems);
    }

    @Test
    void noNewShadersOutsideTheConvention() throws IOException {
        Set<String> found = new TreeSet<>();
        try (Stream<Path> s = Files.walk(SRC)) {
            for (Path p : s.filter(Files::isRegularFile).toList()) {
                String rel = SRC.relativize(p).toString().replace('\\', '/');
                if (p.startsWith(PORTABLE) || rel.startsWith("test/") || rel.startsWith("shadercheck/")
                        || rel.equals("main/java/ee/vance/antimatter/gpu/PortableGlsl.java")) {
                    continue;
                }
                String name = p.getFileName().toString();
                boolean shaderFile = PortableGlsl.Stage.of(name) != null || name.endsWith(".glsl");
                boolean inline = name.endsWith(".java") && Files.readString(p).contains("#version");
                if (shaderFile || inline) {
                    found.add(rel);
                }
            }
        }
        found.removeAll(LEGACY);
        assertEquals(Set.of(), found, "new shaders must be portable files in assets/antimatter/shaders/gpu");
    }

    @Test
    void rulesCatchTheCommonMistakes() {
        String bad = """
                #version 150
                in vec3 Position;
                uniform mat4 ModelView;
                layout(std140, binding = 0) uniform Block { vec4 a; };
                uniform Other { vec4 b; };
                varying vec4 c;
                void main() { gl_Position = ModelView * vec4(Position, 1.0) + vec4(gl_VertexID); gl_FragColor = vec4(0); }
                """;
        List<String> p = PortableGlsl.check("bad.vsh", PortableGlsl.Stage.VERTEX, bad);
        String all = String.join("\n", p);
        assertTrue(all.contains("must start with #version 330"), all);
        assertTrue(all.contains("without layout(location"), all);
        assertTrue(all.contains("loose uniform 'mat4'"), all);
        assertTrue(all.contains("no binding/set"), all);
        assertTrue(all.contains("uniform blocks are layout(std140)"), all);
        assertTrue(all.contains("'varying'"), all);
        assertTrue(all.contains("use gl_VertexIndex"), all);
        assertTrue(all.contains("'gl_FragColor'"), all);
    }

    @Test
    void pairsMustMatchByLocationNameAndType() {
        String vs = "#version 330\n#extension GL_ARB_separate_shader_objects : require\nlayout(location = 0) out vec4 a;\nlayout(location = 1) out vec2 uv;\nvoid main() {}\n";
        String fs = "#version 330\n#extension GL_ARB_separate_shader_objects : require\nlayout(location = 0) in vec4 a;\nlayout(location = 2) in vec2 uv;\nlayout(location = 0) out vec4 o;\nvoid main() {}\n";
        List<String> p = PortableGlsl.checkPair("x.vsh", vs, "x.fsh", fs);
        assertEquals(1, p.size(), String.join("\n", p));
        assertTrue(p.get(0).contains("'uv' differs"));
    }

    @Test
    void glTranslationKeepsLinesAndMovesLocationsToTheLinker() {
        String src = """
                #version 330
                #extension GL_ARB_separate_shader_objects : require
                layout(location = 0) in vec3 Position;
                layout(location = 3) flat out int id; // comment
                layout(std140) uniform U { vec4 c; };
                void main() { gl_Position = vec4(Position, float(gl_VertexIndex + gl_InstanceIndex)); id = 0; }
                """;
        List<PortableGlsl.Io> io = new ArrayList<>();
        String gl150 = PortableGlsl.toGl(src, PortableGlsl.Stage.VERTEX, false, io);
        assertEquals(src.split("\n", -1).length, gl150.split("\n", -1).length);
        assertTrue(gl150.startsWith("#version 150\n\nin vec3 Position;\nflat out int id;\n"), gl150);
        assertTrue(gl150.contains("gl_VertexID + gl_InstanceID"), gl150);
        assertFalse(gl150.contains("location"), gl150);
        assertEquals(List.of(new PortableGlsl.Io(0, "", true, "vec3", "Position", 3), new PortableGlsl.Io(3, "flat", false, "int", "id", 4)), io);
        assertTrue(PortableGlsl.toGl(src, PortableGlsl.Stage.VERTEX, true, new ArrayList<>()).startsWith("#version 330 core\n"));
        assertEquals(List.of(), PortableGlsl.check("ok.vsh", PortableGlsl.Stage.VERTEX, src));
    }
}
