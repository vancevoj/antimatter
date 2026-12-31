package ee.vance.antimatter.terrain;

import ee.vance.antimatter.gpu.RenderPass;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL40C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GL44C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

/**
 * Every raw OpenGL call of the terrain renderer, in one place (portability rule: the 26.x port renders through
 * renderpearl with Vulkan first, so feature logic must not speak GL directly). Buffers are plain ids, vertex arrays are
 * set up from a format id, draws take native arrays. The notes list how each piece maps to Vulkan.
 *
 * <p>Binding points: uploads and copies use COPY_READ/COPY_WRITE, which are not vertex array state, so nothing that
 * vanilla has bound is disturbed.
 */
final class TerrainGl {
    static final int TRIANGLES = GL11C.GL_TRIANGLES;
    static final int UINT = GL11C.GL_UNSIGNED_INT;
    static final int STATIC = GL15C.GL_STATIC_DRAW;
    static final int STREAM = GL15C.GL_STREAM_DRAW;
    static final int STREAM_READ = GL15C.GL_STREAM_READ;

    private TerrainGl() {
    }

    // ---------------------------------------------------------------- capabilities and state

    static GLCapabilities caps() {
        return GL.getCapabilities();
    }

    static boolean coreRegions() {
        GLCapabilities c = caps();
        return (c.OpenGL32 || c.GL_ARB_draw_elements_base_vertex) && (c.OpenGL31 || c.GL_ARB_texture_buffer_object)
                && (c.OpenGL31 || c.GL_ARB_copy_buffer);
    }

    /** The driver rasterizes on the CPU (Mesa llvmpipe, softpipe, swrast; SwiftShader; Microsoft's basic renderer). */
    private static Boolean software;

    static boolean softwareRenderer() {
        if (software == null) {
            software = detectSoftware();
        }
        return software;
    }

    private static boolean detectSoftware() {
        String r = GL11C.glGetString(GL11C.GL_RENDERER);
        if (r == null) {
            return false;
        }
        String s = r.toLowerCase(java.util.Locale.ROOT);
        return s.contains("llvmpipe") || s.contains("softpipe") || s.contains("swrast") || s.contains("swiftshader")
                || s.contains("software rasterizer") || s.contains("basic render");
    }

    /** gl_DrawID in shaders (GL 4.6 or ARB_shader_draw_parameters). */
    static boolean drawParameters() {
        GLCapabilities c = caps();
        return c.OpenGL46 || c.GL_ARB_shader_draw_parameters;
    }

    private static int uboAlign = -1;

    /** GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT. */
    static int uboAlignment() {
        if (uboAlign < 0) {
            uboAlign = Math.max(16, GL11C.glGetInteger(GL31C.GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT));
        }
        return uboAlign;
    }

    /**
     * The indirect path's pieces: storage buffers, indirect multi-draws with base instances, early fragment tests, buffer
     * clears and binding qualifiers. GL 4.3 has them all; so does an older context that offers them as extensions.
     * NVIDIA gives exactly the version asked for once a mod asks for 3.3 (Veil raises vanilla's 3.2 request to 3.3, and
     * a 3.2 request gets 4.6), while it still offers every 4.x feature as an extension: packs with Veil (Sable, Create
     * Aeronautics) ran the slow 3.3 path for that alone.
     */
    static boolean indirectAndStorage() {
        GLCapabilities c = caps();
        return c.OpenGL43 || extensionsFor43();
    }

    /** The GL 4.3 pieces as extensions of a 3.3 context (shaders are then compiled as 330 with those extensions). */
    static boolean extensionsFor43() {
        GLCapabilities c = caps();
        return !c.OpenGL43 && c.OpenGL33 && c.GL_ARB_shader_storage_buffer_object && c.GL_ARB_multi_draw_indirect
                && c.GL_ARB_draw_indirect && c.GL_ARB_base_instance && c.GL_ARB_shader_image_load_store
                && c.GL_ARB_shading_language_420pack && c.GL_ARB_clear_buffer_object;
    }

    static boolean queriesAndConditional() {
        GLCapabilities c = caps();
        return (c.OpenGL33 || c.GL_ARB_occlusion_query2) && c.OpenGL30;
    }

    static boolean bufferStorage() {
        GLCapabilities c = caps();
        return c.OpenGL44 || c.GL_ARB_buffer_storage;
    }

    /** Back faces culled with counter-clockwise front faces (vanilla's terrain state). */
    // GL state as GlStateManager tracks it: a glGet makes a threaded driver (NVIDIA) wait until its command queue is
    // processed, which cost the store about 0.2 ms per frame with an RTX 4060. Cull mode and front face, which vanilla
    // never changes, are asked from the driver only every 4096 calls.
    private static java.lang.reflect.Field cullEnabledField;
    private static Object cullEnabledState;
    private static java.lang.reflect.Field depthMaskField;
    private static Object depthState;
    private static boolean trackedOk;
    private static boolean trackedLooked;
    private static boolean modeBackCcw;
    private static int modeAge = 1 << 20; // asked on first use

    private static boolean tracked() {
        if (!trackedLooked) {
            trackedLooked = true;
            try {
                Class<?> gsm = com.mojang.blaze3d.platform.GlStateManager.class;
                java.lang.reflect.Field cf = gsm.getDeclaredField("CULL");
                cf.setAccessible(true);
                Object cull = cf.get(null);
                java.lang.reflect.Field ef = cull.getClass().getDeclaredField("enable");
                ef.setAccessible(true);
                cullEnabledState = ef.get(cull);
                cullEnabledField = cullEnabledState.getClass().getDeclaredField("enabled");
                cullEnabledField.setAccessible(true);
                java.lang.reflect.Field df = gsm.getDeclaredField("DEPTH");
                df.setAccessible(true);
                depthState = df.get(null);
                depthMaskField = depthState.getClass().getDeclaredField("mask");
                depthMaskField.setAccessible(true);
                cullEnabledField.getBoolean(cullEnabledState);
                depthMaskField.getBoolean(depthState);
                trackedOk = true;
            } catch (Throwable t) {
                trackedOk = false;
            }
            ee.vance.antimatter.core.Log.info("Terrain: cull and depth mask state read " + (trackedOk ? "from GlStateManager" : "from the driver (glGet)"));
        }
        return trackedOk;
    }

    static boolean cullsBackCcw() {
        return cullEnabled() && cullModeBackCcw();
    }

    /** Cull mode back and front faces counter-clockwise, whether or not culling is on now. */
    static boolean cullModeBackCcw() {
        if (modeAge++ >= 4096 || !tracked()) {
            modeAge = 0;
            modeBackCcw = GL11C.glGetInteger(GL11C.GL_CULL_FACE_MODE) == GL11C.GL_BACK && GL11C.glGetInteger(GL11C.GL_FRONT_FACE) == GL11C.GL_CCW;
        }
        return modeBackCcw;
    }

    static boolean cullEnabled() {
        if (tracked()) {
            try {
                return cullEnabledField.getBoolean(cullEnabledState);
            } catch (Throwable t) {
                trackedOk = false;
            }
        }
        return GL11C.glIsEnabled(GL11C.GL_CULL_FACE);
    }

    static boolean depthWriteMask() {
        if (tracked()) {
            try {
                return depthMaskField.getBoolean(depthState);
            } catch (Throwable t) {
                trackedOk = false;
            }
        }
        return GL11C.glGetBoolean(GL11C.GL_DEPTH_WRITEMASK);
    }

    static int maxTextureBufferTexels() {
        return GL11C.glGetInteger(GL31C.GL_MAX_TEXTURE_BUFFER_SIZE);
    }

    // ---------------------------------------------------------------- buffers

    static int bufCreate(long bytes, int usage) {
        return allocate(bytes, usage, 0);
    }

    /** Create a larger store with the old bytes at the front and the new space zero-filled where supported. */
    static int bufGrow(int previous, long oldBytes, long bytes) {
        if (previous == 0 || oldBytes <= 0 || oldBytes >= bytes) {
            throw new IllegalArgumentException("Invalid terrain buffer growth");
        }
        int fresh = allocate(bytes, STATIC, oldBytes);
        bufCopy(previous, 0, fresh, 0, oldBytes);
        return fresh;
    }

    private static int allocate(long bytes, int usage, long copied) {
        int id = GL15C.glGenBuffers();
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, id);
        GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, bytes, usage);
        ee.vance.antimatter.gpu.gl.GlBufferInit.initialize(caps(), bytes, copied);
        return id;
    }

    static int bufCreate() {
        return GL15C.glGenBuffers();
    }

    /** Respecifies the whole store (orphaning) from native memory, or uninitialized when {@code addr} is 0. */
    static void bufData(int id, long bytes, long addr, int usage) {
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, id);
        if (addr == 0) {
            GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, bytes, usage);
        } else {
            GL15C.nglBufferData(GL31C.GL_COPY_WRITE_BUFFER, bytes, addr, usage);
        }
    }

    static void bufData(int id, ByteBuffer data, int usage) {
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, id);
        GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, data, usage);
    }

    static void bufSub(int id, long offset, long bytes, long addr) {
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, id);
        GL15C.nglBufferSubData(GL31C.GL_COPY_WRITE_BUFFER, offset, bytes, addr);
    }

    static void bufCopy(int from, long fromOffset, int to, long toOffset, long bytes) {
        GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, from);
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, to);
        GL31C.glCopyBufferSubData(GL31C.GL_COPY_READ_BUFFER, GL31C.GL_COPY_WRITE_BUFFER, fromOffset, toOffset, bytes);
    }

    static long bufSize(int id) {
        GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, id);
        return GL15C.glGetBufferParameteri(GL31C.GL_COPY_READ_BUFFER, GL15C.GL_BUFFER_SIZE);
    }

    /** Reads {@code dst.remaining()} bytes from {@code offset} (waits for the GPU). */
    static void bufReadRange(int id, long offset, ByteBuffer dst) {
        GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, id);
        GL15C.glGetBufferSubData(GL31C.GL_COPY_READ_BUFFER, offset, dst);
    }

    static void bufRead(int id, ByteBuffer dst) {
        GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, id);
        GL15C.glGetBufferSubData(GL31C.GL_COPY_READ_BUFFER, 0, dst);
    }

    /** Fills a buffer of 32 bit words with zero (GL 4.3). */
    static void bufClearU32(int id) {
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, id);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            GL43C.glClearBufferData(GL31C.GL_COPY_WRITE_BUFFER, GL30C.GL_R32UI, GL30C.GL_RED_INTEGER, GL11C.GL_UNSIGNED_INT, stack.ints(0));
        }
    }

    static void bufDelete(int id) {
        if (id != 0) {
            GL15C.glDeleteBuffers(id);
        }
    }

    /** Immutable storage mapped once for writing, persistent and coherent (GL 4.4). Returns the address, 0 on failure. */
    static long bufMapPersistent(int id, long bytes) {
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, id);
        int flags = GL30C.GL_MAP_WRITE_BIT | GL44C.GL_MAP_PERSISTENT_BIT | GL44C.GL_MAP_COHERENT_BIT;
        GL44C.glBufferStorage(GL31C.GL_COPY_WRITE_BUFFER, bytes, flags);
        ByteBuffer map = GL30C.glMapBufferRange(GL31C.GL_COPY_WRITE_BUFFER, 0, bytes, flags);
        return map == null ? 0 : MemoryUtil.memAddress(map);
    }

    static void bufUnmap(int id) {
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, id);
        GL15C.glUnmapBuffer(GL31C.GL_COPY_WRITE_BUFFER);
    }

    // ---------------------------------------------------------------- vertex arrays

    static int vaoCreate() {
        return GL30C.glGenVertexArrays();
    }

    static void vaoBind(int vao) {
        GL30C.glBindVertexArray(vao);
    }

    static void vaoDelete(int vao) {
        if (vao != 0) {
            GL30C.glDeleteVertexArrays(vao);
        }
    }

    /**
     * {@code offGrid}: the page holds the 24 byte float position layout ({@code MeshPrep.compactOffGrid}, base stream 3),
     * not the 24 byte fixed point one: Position is read as four floats (w = the tagged light word), UV0 as unsigned shorts.
     */
    static void vaoSetupTerrain(int format, int vbo, int stride, boolean offGrid, int elementBuffer, int side, ExtVertex.Layout layout) {
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, vbo);
        GL20C.glEnableVertexAttribArray(0);
        GL20C.glEnableVertexAttribArray(1);
        GL20C.glEnableVertexAttribArray(2);
        GL20C.glEnableVertexAttribArray(3);
        GL20C.glEnableVertexAttribArray(5);
        GL20C.glDisableVertexAttribArray(6);
        GL20C.glDisableVertexAttribArray(7);
        if (offGrid && format == Terrain.FORMAT_FIXED && stride == 24) {
            GL20C.glVertexAttribPointer(0, 4, GL15C.GL_FLOAT, false, stride, 0L);
            GL20C.glVertexAttribPointer(1, 4, GL15C.GL_UNSIGNED_BYTE, true, stride, MeshPrep.OFF_GRID_COLOR);
            GL20C.glVertexAttribPointer(2, 2, GL15C.GL_UNSIGNED_SHORT, false, stride, MeshPrep.OFF_GRID_UV);
            GL30C.glVertexAttribIPointer(3, 2, GL15C.GL_UNSIGNED_BYTE, stride, MeshPrep.OFF_GRID_LIGHT);
            GL20C.glDisableVertexAttribArray(4);
            GL30C.glVertexAttribIPointer(5, 1, GL15C.GL_UNSIGNED_BYTE, stride, MeshPrep.OFF_GRID_SLOT);
            vaoSetupPack(layout == null ? 0 : side, layout, vbo, stride, MeshPrep.OFF_GRID_COLOR, 4);
            GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, elementBuffer);
            return;
        }
        // a 28 byte page under the fixed format holds float positions (CompactVertex.EXACT): the compact layout
        boolean fixed = format == Terrain.FORMAT_FIXED && stride != 28;
        boolean small = fixed && (stride == 16 || stride == 20);
        GL20C.glVertexAttribPointer(0, fixed ? 4 : 3, fixed ? GL15C.GL_SHORT : GL15C.GL_FLOAT, false, stride, 0L);
        GL20C.glVertexAttribPointer(1, small ? 3 : 4, GL15C.GL_UNSIGNED_BYTE, true, stride, fixed ? 8L : 12L);
        GL20C.glVertexAttribPointer(2, 2, small && stride == 16 ? GL15C.GL_UNSIGNED_SHORT : GL15C.GL_FLOAT, false, stride, fixed ? 12L : 16L);
        if (format == Terrain.FORMAT_BLOCK) {
            GL30C.glVertexAttribIPointer(3, 2, GL15C.GL_SHORT, stride, 24L);
            GL20C.glEnableVertexAttribArray(4);
            GL20C.glVertexAttribPointer(4, 3, GL15C.GL_BYTE, true, stride, 28L);
            GL30C.glVertexAttribIPointer(5, 1, GL15C.GL_UNSIGNED_BYTE, stride, 31L);
        } else {
            // compact: light as two unsigned bytes, slot, one spare byte; Normal is unused by the shader
            GL30C.glVertexAttribIPointer(3, 2, GL15C.GL_UNSIGNED_BYTE, stride, small ? 6L : stride - 4L);
            GL20C.glDisableVertexAttribArray(4);
            GL30C.glVertexAttribIPointer(5, 1, GL15C.GL_UNSIGNED_BYTE, stride, small ? 11L : stride - 2L);
        }
        vaoSetupPack(layout == null ? 0 : side, layout, vbo, stride, fixed ? 8 : 12, small ? 3 : 4);
        GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, elementBuffer);
    }

    /**
     * The pack stream ({@link ExtVertex}) at UV2, Normal and the {@code ShaderBridge.EXT_*} locations, or those pack
     * locations off ({@code side} 0). All pack attributes are read as floats: the ids and offsets are exact small integers.
     * A pack dedup layout leaves location 3 (UV2) on the base stream's light bytes as the base set it up, and reads the
     * colour from the base stream {@code vbo} ({@code baseStride} bytes, colour at {@code colorOffset} with
     * {@code colorComponents} normalized unsigned bytes, a missing alpha reading 1.0 as 255 does).
     */
    private static void vaoSetupPack(int side, ExtVertex.Layout layout, int vbo, int baseStride, int colorOffset, int colorComponents) {
        // every pack location off first: a packed layout leaves out what the pack's programs never declare
        for (int[] at : ExtVertex.ATTRIBUTES) {
            GL20C.glDisableVertexAttribArray(at[0]);
        }
        if (side == 0) {
            return;
        }
        int stride = layout.stride;
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, side);
        if (layout.uv2 >= 0) GL30C.glVertexAttribIPointer(3, 2, GL15C.GL_SHORT, stride, layout.uv2);
        GL20C.glEnableVertexAttribArray(4);
        GL20C.glVertexAttribPointer(4, 3, GL15C.GL_BYTE, true, stride, layout.normal);
        for (int[] at : layout.attributes) {
            // only inside the record: ExtVertexTest proves every attribute ends within the pack stride
            if (at[1] + at[2] * ExtVertex.typeBytes(at[3]) > stride) {
                throw new IllegalStateException("pack attribute at location " + at[0] + " does not fit a " + stride + " byte record");
            }
            GL20C.glEnableVertexAttribArray(at[0]);
            GL20C.glVertexAttribPointer(at[0], at[2], at[3], at[4] != 0, stride, at[1]);
        }
        if (layout.colorBase) {
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, vbo);
            GL20C.glEnableVertexAttribArray(ee.vance.antimatter.api.ShaderBridge.EXT_COLOR);
            GL20C.glVertexAttribPointer(ee.vance.antimatter.api.ShaderBridge.EXT_COLOR, colorComponents, GL15C.GL_UNSIGNED_BYTE, true,
                    baseStride, colorOffset);
        }
    }

    /**
     * Section camera offsets as an instanced attribute of the bound vertex array: location 8, one vec3 (16 byte stride)
     * per instance, so a draw command's base instance picks its section's entry. 0 = attribute off.
     */
    static void vaoSetupSectionOffset(int buf) {
        if (buf == 0) {
            GL20C.glDisableVertexAttribArray(8);
            return;
        }
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, buf);
        GL20C.glEnableVertexAttribArray(8);
        GL20C.glVertexAttribPointer(8, 3, GL11C.GL_FLOAT, false, 16, 0L);
        GL33C.glVertexAttribDivisor(8, 1);
    }

    /** Instanced box corners (min xyz, max xyz floats per instance) at locations 0 and 1, into the bound vertex array. */
    static void vaoSetupBoxes(int vbo, long byteOffset) {
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, vbo);
        GL20C.glEnableVertexAttribArray(0);
        GL20C.glEnableVertexAttribArray(1);
        GL33C.glVertexAttribDivisor(0, 1);
        GL33C.glVertexAttribDivisor(1, 1);
        GL20C.glVertexAttribPointer(0, 3, GL11C.GL_FLOAT, false, 24, byteOffset);
        GL20C.glVertexAttribPointer(1, 3, GL11C.GL_FLOAT, false, 24, byteOffset + 12);
    }

    // ---------------------------------------------------------------- programs and uniforms

    /** Compiles and links a program; attribute locations come from the shaders' explicit layouts. */
    static int program(String vsh, String fsh) {
        int vs = compile(GL20C.GL_VERTEX_SHADER, vsh);
        int fs = compile(GL20C.GL_FRAGMENT_SHADER, fsh);
        int p = GL20C.glCreateProgram();
        GL20C.glAttachShader(p, vs);
        GL20C.glAttachShader(p, fs);
        GL20C.glLinkProgram(p);
        GL20C.glDeleteShader(vs);
        GL20C.glDeleteShader(fs);
        if (GL20C.glGetProgrami(p, GL20C.GL_LINK_STATUS) == 0) {
            String log = GL20C.glGetProgramInfoLog(p);
            GL20C.glDeleteProgram(p);
            throw new IllegalStateException("link: " + log);
        }
        return p;
    }

    private static int compile(int type, String src) {
        int s = GL20C.glCreateShader(type);
        GL20C.glShaderSource(s, src);
        GL20C.glCompileShader(s);
        if (GL20C.glGetShaderi(s, GL20C.GL_COMPILE_STATUS) == 0) {
            String log = GL20C.glGetShaderInfoLog(s);
            GL20C.glDeleteShader(s);
            throw new IllegalStateException("compile: " + log);
        }
        return s;
    }

    static void programDelete(int p) {
        if (p != 0) {
            GL20C.glDeleteProgram(p);
        }
    }

    static int uniformLocation(int program, String name) {
        return GL20C.glGetUniformLocation(program, name);
    }

    static int attribLocation(int program, String name) {
        return GL20C.glGetAttribLocation(program, name);
    }

    /** Sets a uniform of the current program. */
    static void uniform1i(int location, int value) {
        GL20C.glUniform1i(location, value);
    }

    /** Binds a program's std140 block to a binding point (GL 3.1; layout(binding) needs 4.2). */
    static void blockBinding(int program, String block, int binding) {
        int index = GL31C.glGetUniformBlockIndex(program, block);
        if (index != GL31C.GL_INVALID_INDEX) {
            GL31C.glUniformBlockBinding(program, index, binding);
        }
    }

    /** Writes two matrices (std140: two mat4, 128 bytes) into a uniform buffer and binds it. */
    private static final float[] NO_DELTA = new float[3];

    static void viewBlock(int buffer, int binding, Matrix4f proj, Matrix4f view) {
        viewBlock(buffer, binding, proj, view, NO_DELTA);
    }

    /** Projection, model-view and a vec4 offset (xyz) added to every box corner, std140. */
    static void viewBlock(int buffer, int binding, Matrix4f proj, Matrix4f view, float[] delta) {
        viewBlock(buffer, binding, proj, view, delta, 0f);
    }

    /** As above, with {@code w} in the offset's fourth component (the box test: its longest command run). */
    static void viewBlock(int buffer, int binding, Matrix4f proj, Matrix4f view, float[] delta, float w) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer m = stack.mallocFloat(36);
            proj.get(0, m);
            view.get(16, m);
            m.put(32, delta[0]).put(33, delta[1]).put(34, delta[2]).put(35, w);
            GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER, buffer);
            GL15C.glBufferData(GL31C.GL_UNIFORM_BUFFER, m, GL15C.GL_STREAM_DRAW);
            GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER, 0);
        }
        GL30C.glBindBufferBase(GL31C.GL_UNIFORM_BUFFER, binding, buffer);
    }

    /** Binds a range of a buffer as a uniform block (std140). */
    static void uniformRange(int binding, int buffer, long offset, long size) {
        GL30C.glBindBufferRange(GL31C.GL_UNIFORM_BUFFER, binding, buffer, offset, size);
    }

    /** The source a shader object was compiled from, as the driver got it (after every preprocessor), or null. */
    static String shaderSource(int shader) {
        if (shader <= 0 || !GL20C.glIsShader(shader)) {
            return null;
        }
        int len = GL20C.glGetShaderi(shader, GL20C.GL_SHADER_SOURCE_LENGTH);
        return len <= 1 ? null : GL20C.glGetShaderSource(shader, len);
    }

    /** The shader objects attached to a program: [vertex, fragment], 0 where missing. */
    static int[] programShaders(int program) {
        int[] out = new int[2];
        try (MemoryStack stack = MemoryStack.stackPush()) {
            java.nio.IntBuffer count = stack.mallocInt(1);
            java.nio.IntBuffer ids = stack.mallocInt(8);
            GL20C.glGetAttachedShaders(program, count, ids);
            for (int i = 0; i < count.get(0); i++) {
                int sh = ids.get(i);
                int type = GL20C.glGetShaderi(sh, GL20C.GL_SHADER_TYPE);
                if (type == GL20C.GL_VERTEX_SHADER) {
                    out[0] = sh;
                } else if (type == GL20C.GL_FRAGMENT_SHADER) {
                    out[1] = sh;
                }
            }
        }
        return out;
    }

    /**
     * Uniforms of {@code dst} outside {@code managed} (the ones a mod added to vanilla's shader and sets on vanilla's
     * program), found by name in {@code src}: entries of four ints (kind, source location, target location, columns),
     * kind 0 float vector, 1 int vector or sampler, 2 matrix. Array uniforms are listed element by element.
     */
    /** Names of a program's active uniforms outside blocks (array names without "[0]"). */
    static java.util.List<String> activeUniformNames(int program) {
        int n = GL20C.glGetProgrami(program, GL20C.GL_ACTIVE_UNIFORMS);
        java.util.List<String> out = new java.util.ArrayList<>(n);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            java.nio.IntBuffer size = stack.mallocInt(1);
            java.nio.IntBuffer type = stack.mallocInt(1);
            for (int i = 0; i < n; i++) {
                String name = GL20C.glGetActiveUniform(program, i, size, type);
                out.add(name.endsWith("[0]") ? name.substring(0, name.length() - 3) : name);
            }
        }
        return out;
    }

    /** {@code names}, when given, gets the uniform name of every plan entry. */
    static int[] mirrorPlan(int src, int dst, java.util.Set<String> managed, java.util.List<String> names) {
        int n = GL20C.glGetProgrami(dst, GL20C.GL_ACTIVE_UNIFORMS);
        it.unimi.dsi.fastutil.ints.IntArrayList plan = new it.unimi.dsi.fastutil.ints.IntArrayList();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            java.nio.IntBuffer size = stack.mallocInt(1);
            java.nio.IntBuffer type = stack.mallocInt(1);
            java.nio.IntBuffer one = stack.mallocInt(1);
            java.nio.IntBuffer block = stack.mallocInt(1);
            for (int i = 0; i < n; i++) {
                String name = GL20C.glGetActiveUniform(dst, i, size, type);
                one.put(0, i);
                GL31C.glGetActiveUniformsiv(dst, one, GL31C.GL_UNIFORM_BLOCK_INDEX, block);
                if (block.get(0) != -1) {
                    continue; // block members come from buffers, not program state
                }
                String base = name.endsWith("[0]") ? name.substring(0, name.length() - 3) : name;
                if (managed.contains(base)) {
                    continue;
                }
                int t = type.get(0);
                int kind;
                int cols;
                switch (t) {
                    case GL11C.GL_FLOAT -> { kind = 0; cols = 1; }
                    case GL20C.GL_FLOAT_VEC2 -> { kind = 0; cols = 2; }
                    case GL20C.GL_FLOAT_VEC3 -> { kind = 0; cols = 3; }
                    case GL20C.GL_FLOAT_VEC4 -> { kind = 0; cols = 4; }
                    case GL11C.GL_INT, GL20C.GL_BOOL -> { kind = 1; cols = 1; }
                    case GL20C.GL_INT_VEC2, GL20C.GL_BOOL_VEC2 -> { kind = 1; cols = 2; }
                    case GL20C.GL_INT_VEC3, GL20C.GL_BOOL_VEC3 -> { kind = 1; cols = 3; }
                    case GL20C.GL_INT_VEC4, GL20C.GL_BOOL_VEC4 -> { kind = 1; cols = 4; }
                    case GL20C.GL_FLOAT_MAT2 -> { kind = 2; cols = 2; }
                    case GL20C.GL_FLOAT_MAT3 -> { kind = 2; cols = 3; }
                    case GL20C.GL_FLOAT_MAT4 -> { kind = 2; cols = 4; }
                    default -> {
                        // samplers of every dimension are ints (the texture unit)
                        kind = 1;
                        cols = 1;
                    }
                }
                int count = size.get(0);
                for (int e = 0; e < count; e++) {
                    String el = count > 1 || name.endsWith("[0]") ? base + "[" + e + "]" : name;
                    int sl = GL20C.glGetUniformLocation(src, el);
                    int dl = GL20C.glGetUniformLocation(dst, el);
                    if (dl < 0) {
                        continue;
                    }
                    if (sl < 0) {
                        return null; // the target reads a value vanilla's program does not have: cannot mirror it
                    }
                    plan.add(kind);
                    plan.add(sl);
                    plan.add(dl);
                    plan.add(cols);
                    if (names != null) {
                        names.add(el);
                    }
                }
            }
        }
        return plan.toIntArray();
    }

    /**
     * Copies the plan's uniforms into the current program. An entry with a source {@link com.mojang.blaze3d.shaders.Uniform}
     * (the value object vanilla's shader instance holds for it: mods such as Sable and Veil set their chunk uniforms
     * through those) is uploaded from that object, exactly what vanilla's apply() would upload into vanilla's program
     * at this point, without asking the driver; the rest are read back from vanilla's program (a glGet, which makes a
     * threaded driver wait for its queue).
     */
    static void mirror(int src, int[] plan, com.mojang.blaze3d.shaders.Uniform[] from) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer f = stack.mallocFloat(16);
            java.nio.IntBuffer v = stack.mallocInt(4);
            for (int i = 0; i < plan.length; i += 4) {
                int kind = plan[i];
                int sl = plan[i + 1];
                int dl = plan[i + 2];
                int cols = plan[i + 3];
                com.mojang.blaze3d.shaders.Uniform u = from == null ? null : from[i >> 2];
                if (u != null) {
                    if (kind == 1) {
                        java.nio.IntBuffer b = u.getIntBuffer();
                        b.rewind();
                        switch (cols) {
                            case 1 -> GL20C.glUniform1iv(dl, b);
                            case 2 -> GL20C.glUniform2iv(dl, b);
                            case 3 -> GL20C.glUniform3iv(dl, b);
                            default -> GL20C.glUniform4iv(dl, b);
                        }
                    } else if (kind == 0) {
                        FloatBuffer b = u.getFloatBuffer();
                        b.rewind();
                        switch (cols) {
                            case 1 -> GL20C.glUniform1fv(dl, b);
                            case 2 -> GL20C.glUniform2fv(dl, b);
                            case 3 -> GL20C.glUniform3fv(dl, b);
                            default -> GL20C.glUniform4fv(dl, b);
                        }
                    } else {
                        FloatBuffer b = u.getFloatBuffer();
                        b.clear();
                        switch (cols) {
                            case 2 -> GL20C.glUniformMatrix2fv(dl, false, b);
                            case 3 -> GL20C.glUniformMatrix3fv(dl, false, b);
                            default -> GL20C.glUniformMatrix4fv(dl, false, b);
                        }
                    }
                    continue;
                }
                if (kind == 1) {
                    GL20C.glGetUniformiv(src, sl, v);
                    switch (cols) {
                        case 1 -> GL20C.glUniform1i(dl, v.get(0));
                        case 2 -> GL20C.glUniform2i(dl, v.get(0), v.get(1));
                        case 3 -> GL20C.glUniform3i(dl, v.get(0), v.get(1), v.get(2));
                        default -> GL20C.glUniform4i(dl, v.get(0), v.get(1), v.get(2), v.get(3));
                    }
                } else {
                    GL20C.glGetUniformfv(src, sl, f);
                    if (kind == 0) {
                        switch (cols) {
                            case 1 -> GL20C.glUniform1f(dl, f.get(0));
                            case 2 -> GL20C.glUniform2f(dl, f.get(0), f.get(1));
                            case 3 -> GL20C.glUniform3f(dl, f.get(0), f.get(1), f.get(2));
                            default -> GL20C.glUniform4f(dl, f.get(0), f.get(1), f.get(2), f.get(3));
                        }
                    } else {
                        f.limit(cols * cols);
                        switch (cols) {
                            case 2 -> GL20C.glUniformMatrix2fv(dl, false, f);
                            case 3 -> GL20C.glUniformMatrix3fv(dl, false, f);
                            default -> GL20C.glUniformMatrix4fv(dl, false, f);
                        }
                        f.limit(16);
                    }
                }
            }
        }
    }

    static boolean hasBlock(int program, String block) {
        return GL31C.glGetUniformBlockIndex(program, block) != GL31C.GL_INVALID_INDEX;
    }

    static void unbindBlock(int binding) {
        GL30C.glBindBufferBase(GL31C.GL_UNIFORM_BUFFER, binding, 0);
    }

    static void storage(int binding, int buffer) {
        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, binding, buffer);
    }

    // ---------------------------------------------------------------- texture buffer (per-section offsets)

    static int textureCreate() {
        return GL11C.glGenTextures();
    }

    static void textureDelete(int tex) {
        if (tex != 0) {
            GL11C.glDeleteTextures(tex);
        }
    }

    /** Binds an RGBA32F texture buffer on a unit, leaving the active unit as it was. */
    static void textureBufferBind(int unit, int texture, int attachBuffer) {
        int saved = com.mojang.blaze3d.platform.GlStateManager._getActiveTexture();
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
        GL11C.glBindTexture(GL31C.GL_TEXTURE_BUFFER, texture);
        if (attachBuffer != 0) {
            GL31C.glTexBuffer(GL31C.GL_TEXTURE_BUFFER, GL30C.GL_RGBA32F, attachBuffer);
        }
        GL13C.glActiveTexture(saved);
    }

    // ---------------------------------------------------------------- draws

    static void multiDrawBaseVertex(long counts, long offsets, int n, long baseVertices) {
        GL32C.nglMultiDrawElementsBaseVertex(GL11C.GL_TRIANGLES, counts, GL11C.GL_UNSIGNED_INT, offsets, n, baseVertices);
    }

    static void drawBaseVertex(int count, long byteOffset, int baseVertex) {
        GL32C.glDrawElementsBaseVertex(GL11C.GL_TRIANGLES, count, GL11C.GL_UNSIGNED_INT, byteOffset, baseVertex);
    }

    /** Indirect multi-draw of {@code n} 20 byte commands at {@code byteOffset} of {@code commands} (GL 4.3). */
    static void multiDrawIndirect(int commands, long byteOffset, int n, RenderPass.IndexType indexType) {
        int type = indexType == RenderPass.IndexType.U16 ? GL11C.GL_UNSIGNED_SHORT : GL11C.GL_UNSIGNED_INT;
        GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, commands);
        GL43C.glMultiDrawElementsIndirect(GL11C.GL_TRIANGLES, type, byteOffset, n, 20);
    }

    // Commands in the checked CPU list are immutable for this pass.
    static int drawChecked(long address, int length, RenderPass.IndexType indexType) {
        int type = indexType == RenderPass.IndexType.U16 ? GL11C.GL_UNSIGNED_SHORT : GL11C.GL_UNSIGNED_INT;
        int shift = indexType == RenderPass.IndexType.U16 ? 1 : 2;
        int issued = 0;
        for (int i = 0; i < length; i++, address += 20) {
            int count = MemoryUtil.memGetInt(address);
            if (count == 0 || MemoryUtil.memGetInt(address + 4) == 0) continue;
            long first = Integer.toUnsignedLong(MemoryUtil.memGetInt(address + 8)) << shift;
            GL42C.glDrawElementsInstancedBaseVertexBaseInstance(GL11C.GL_TRIANGLES, count, type, first,
                    1, MemoryUtil.memGetInt(address + 12), MemoryUtil.memGetInt(address + 16));
            issued++;
        }
        return issued;
    }

    static void indirectDone() {
        GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, 0);
    }

    /** 36 vertices per box, corners from gl_VertexID, {@code instances} boxes. */
    static void drawBoxes(int instances) {
        GL31C.glDrawArraysInstanced(GL11C.GL_TRIANGLES, 0, 36, instances);
    }

    /** Commands and storage written by shaders become visible to indirect draws and later shader reads. */
    static void barrierAfterBoxTest() {
        GL42C.glMemoryBarrier(GL43C.GL_SHADER_STORAGE_BARRIER_BIT | GL42C.GL_COMMAND_BARRIER_BIT | GL42C.GL_BUFFER_UPDATE_BARRIER_BIT);
    }

    // ---------------------------------------------------------------- queries and conditional rendering

    static void queriesCreate(int[] ids) {
        GL15C.glGenQueries(ids);
    }

    static void queriesDelete(int[] ids) {
        GL15C.glDeleteQueries(ids);
    }

    static void queryBegin(int id) {
        GL15C.glBeginQuery(GL33C.GL_ANY_SAMPLES_PASSED, id);
    }

    static void queryEnd() {
        GL15C.glEndQuery(GL33C.GL_ANY_SAMPLES_PASSED);
    }

    static boolean queryReady(int id) {
        return GL15C.glGetQueryObjecti(id, GL15C.GL_QUERY_RESULT_AVAILABLE) != 0;
    }

    static boolean queryPassed(int id) {
        return GL15C.glGetQueryObjecti(id, GL15C.GL_QUERY_RESULT) != 0;
    }

    /** Following draws run only if the query saw samples; the GPU waits for the result, the CPU never does. */
    static void conditionalBegin(int id) {
        GL30C.glBeginConditionalRender(id, GL30C.GL_QUERY_WAIT);
    }

    static void conditionalEnd() {
        GL30C.glEndConditionalRender();
    }

    // ---------------------------------------------------------------- fences

    /** Immutable storage mapped for reading for the buffer's life (GL 4.4): the CPU reads GPU results after a fence. */
    static long bufMapPersistentRead(int id, long bytes) {
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, id);
        int flags = GL30C.GL_MAP_READ_BIT | GL44C.GL_MAP_PERSISTENT_BIT | GL44C.GL_MAP_COHERENT_BIT;
        GL44C.glBufferStorage(GL31C.GL_COPY_WRITE_BUFFER, bytes, flags);
        ByteBuffer map = GL30C.glMapBufferRange(GL31C.GL_COPY_WRITE_BUFFER, 0, bytes, flags);
        return map == null ? 0 : MemoryUtil.memAddress(map);
    }

    static long fence() {
        return GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
    }

    /**
     * Completion marker for ring reuse: a frame token of {@link ee.vance.antimatter.frame.FrameSync} (stored negated, so
     * it never equals a GL sync handle) while that is usable, else a GL fence. Same meaning for {@link #fenceDone} and
     * {@link #fenceDelete}; a token costs no GL call.
     */
    static long frameFence() {
        if (ee.vance.antimatter.frame.FrameSync.usable()) {
            return -ee.vance.antimatter.frame.FrameSync.token();
        }
        return fence();
    }

    /** True once the GPU passed the fence; never waits. */
    static boolean fenceDone(long fence) {
        if (fence < 0) {
            return ee.vance.antimatter.frame.FrameSync.done(-fence);
        }
        int st = GL32C.glClientWaitSync(fence, 0, 0L);
        return st == GL32C.GL_ALREADY_SIGNALED || st == GL32C.GL_CONDITION_SATISFIED;
    }

    static void fenceDelete(long fence) {
        if (fence > 0) {
            GL32C.glDeleteSync(fence);
        }
    }

    static void finish() {
        GL11C.glFinish();
    }
}
