package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The programs that are started ahead for a pack's chunk layer: which they are and what each of them needs. */
class TerrainCopiesTest {
    private static final String V = "#version 330\nin vec3 Position;\nin vec2 UV0;\nuniform vec3 ChunkOffset;\nvoid main() { gl_Position = vec4(Position + ChunkOffset, 1.0); }\n// amGeometry 12ab\n";
    private static final String F = "#version 330\nlayout(location = 0) out vec4 a;\nvoid main() { a = vec4(1.0); }\n";

    private static List<TerrainShaders.Copy> copies(String v, boolean plain, boolean byInstance, boolean onlyOutputs) {
        return TerrainShaders.copies(v, F, plain, byInstance, onlyOutputs, false, UnaryOperator.identity());
    }

    @Test
    void onePerWayToDraw() {
        assertEquals(1, copies(V, true, true, false).size(), "the shadow pass finds offsets by slot only");
        assertEquals(1, copies(V, false, false, false).size(), "no indirect path");
        assertEquals(2, copies(V, false, true, false).size());
        List<TerrainShaders.Copy> opaque = copies(V, false, true, true);
        assertEquals(3, opaque.size(), "and one without outputs for the depth");
        assertEquals(opaque.get(1).vsh(), opaque.get(2).vsh(), "both put every corner in the same place");
        assertTrue(opaque.get(1).vsh().contains("invariant gl_Position;"));
        assertFalse(opaque.get(2).fsh().contains("out vec4 a"));
    }

    @Test
    void nothingOfThePackIsLost() {
        for (TerrainShaders.Copy c : copies(V, false, true, true)) {
            assertFalse(c.vsh().contains("uniform vec3 ChunkOffset;"));
            assertTrue(c.vsh().contains("#define ChunkOffset "));
            assertTrue(c.vsh().endsWith("// amGeometry 12ab\n"), "its geometry stage is found by this line");
        }
        assertEquals("AmSlot", copies(V, false, true, false).get(0).attributes().get(5));
        assertEquals("AmSecOff", copies(V, false, true, false).get(1).attributes().get(8));
    }

    /** What is started and what the instance is known by later are the same text only if the game's own preprocessor leaves it alone. */
    @Test
    void theGameLeavesFinishedSourcesAsTheyAre() {
        var game = new com.mojang.blaze3d.preprocessor.GlslPreprocessor() {
            @Override
            public String applyImport(boolean quoted, String name) {
                return null;
            }
        };
        for (String s : new String[]{V, F, V.replace("#version 330", "#version 460 compatibility"), "#version 150 core\n#extension GL_ARB_gpu_shader5 : enable\n" + V.substring(13)})
            assertEquals(s, String.join("", game.process(s)));
    }

    @Test
    void sourcesTheStoreCannotCopy() {
        assertTrue(copies(V.replace("uniform vec3 ChunkOffset;", ""), false, true, true).isEmpty());
        assertTrue(copies(V + "uniform vec3 ChunkOffset;", false, true, true).isEmpty());
    }
}
