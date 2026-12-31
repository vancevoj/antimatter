package ee.vance.antimatter.gpu.gl;

import ee.vance.antimatter.gpu.ComputePipeline;
import ee.vance.antimatter.gpu.GpuException;
import ee.vance.antimatter.gpu.PortableGlsl;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL43C;

/**
 * GL 4.3 compute program. Slots are the names given at creation, in order: each name is looked up as a storage
 * block first, then as a uniform block, and bound to binding point = its slot index.
 */
final class GlCompute implements ComputePipeline {
    final int program;
    final int[] slotBinding;

    GlCompute(String shader, String[] uniforms) {
        String src = GlPipeline.source(shader, PortableGlsl.Stage.COMPUTE);
        int s = GlPipeline.compile(GL43C.GL_COMPUTE_SHADER, src, shader + ".csh");
        int p = GL20C.glCreateProgram();
        GL20C.glAttachShader(p, s);
        GL20C.glLinkProgram(p);
        GL20C.glDeleteShader(s);
        if (GL20C.glGetProgrami(p, GL20C.GL_LINK_STATUS) == 0) {
            String log = GL20C.glGetProgramInfoLog(p);
            GL20C.glDeleteProgram(p);
            throw new GpuException("compute " + shader + " did not link: " + log.strip());
        }
        program = p;
        slotBinding = new int[uniforms.length];
        for (int i = 0; i < uniforms.length; i++) {
            slotBinding[i] = i;
            int ssbo = GL43C.glGetProgramResourceIndex(p, GL43C.GL_SHADER_STORAGE_BLOCK, uniforms[i]);
            if (ssbo != GL31C.GL_INVALID_INDEX) {
                GL43C.glShaderStorageBlockBinding(p, ssbo, i);
            } else {
                int ubo = GL31C.glGetUniformBlockIndex(p, uniforms[i]);
                if (ubo != GL31C.GL_INVALID_INDEX) {
                    GL31C.glUniformBlockBinding(p, ubo, i);
                }
            }
        }
    }

    @Override
    public void close() {
        GL20C.glDeleteProgram(program);
    }
}
