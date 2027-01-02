package rip.antimatter.gpu.gl;

import org.junit.jupiter.api.Test;
import rip.antimatter.gpu.PipelineDesc;
import rip.antimatter.gpu.PortableGlsl;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class NumberedTest {
    @Test
    void theNumbersComeFromTheBuffer() {
        for (String shader : new String[]{"land", "land_depth", "corner_test"}) for (boolean glsl330 : new boolean[]{true, false}) {
            String plain = PortableGlsl.toGl(GlPipeline.source(shader, PortableGlsl.Stage.VERTEX), PortableGlsl.Stage.VERTEX, glsl330, new ArrayList<>()), t = GlPipeline.numbered(plain);
            assertTrue(plain.contains("gl_VertexID"), shader);
            assertFalse(t.contains("gl_VertexID"), shader);
            String[] lines = t.split("\n");
            assertTrue(lines[0].startsWith("#version"), shader);
            assertEquals("in uint am_number;", lines[1]);
            assertEquals("in int am_first;", lines[2]);
            assertTrue(t.contains("(am_first + int(am_number))"));
        }
    }

    @Test
    void aShaderWithCornersOfItsOwnHasNoUseForIt() {
        assertThrows(IllegalStateException.class, () -> PipelineDesc.of("x", "x").attrib(0, "Position", PipelineDesc.VertexFormat.FLOAT3, 0).numbered(true));
        assertFalse(PipelineDesc.of("x", "x").attrib(0, "Position", PipelineDesc.VertexFormat.FLOAT3, 0).numbered(false).numbered());
    }
}
