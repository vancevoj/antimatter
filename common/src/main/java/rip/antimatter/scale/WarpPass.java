package rip.antimatter.scale;

import rip.antimatter.core.Feature;
import rip.antimatter.gl.GL;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.util.vector.Matrix4f;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL14.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;
import static org.lwjgl.opengl.GL31.*;
import static org.lwjgl.opengl.GL33.*;

/** The display owns one GL context. Keep the reference fragment passes on the render thread. */
final class WarpPass {
    private static final FloatBuffer matrix = BufferUtils.createFloatBuffer(16);
    private static final int[] bindings = new int[5];
    private static int boxes, vao, velocity, project, resolve, width, height;
    private static int previous, unit, frame, array, vertex;
    private static Framebuffer output;

    static final class Images {
        int color, depth, flow, projected, z, motionFbo, gatherFbo;
        void create() {
            color = texture(GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE);
            depth = texture(GL_DEPTH_COMPONENT24, GL_DEPTH_COMPONENT, GL_UNSIGNED_INT);
            flow = texture(GL_RGBA16F, GL_RGBA, GL_FLOAT);
            projected = texture(GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE);
            z = texture(GL_R32F, GL_RED, GL_FLOAT);
            motionFbo = target(flow, 0);
            gatherFbo = target(projected, z);
        }

        void close() {
            glDeleteFramebuffers(motionFbo);
            glDeleteFramebuffers(gatherFbo);
            glDeleteTextures(color); glDeleteTextures(depth); glDeleteTextures(flow);
            glDeleteTextures(projected); glDeleteTextures(z);
            color = depth = flow = projected = z = motionFbo = gatherFbo = 0;
        }
    }

    private WarpPass() {}

    private static String read(String file) {
        try (InputStream in = WarpPass.class.getResourceAsStream("/assets/antimatter/shaders/fg/" + file)) {
            if (in == null) throw new IllegalStateException("Shader missing " + file);
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) data.write(buf, 0, n);
            return new String(data.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) { throw new IllegalStateException(e); }
    }

    private static int program(String vs, String fs, String... names) {
        String header = "#version 330 core\n";
        int id = Resample.link(header + read(vs), header + read("common.glsl") + fs);
        glUseProgram(id);
        for (int i = 0; i < names.length; i++) glUniform1i(glGetUniformLocation(id, names[i]), i);
        return id;
    }

    private static void init() {
        if (resolve != 0) return;
        velocity = program("entity.vert", read("entity.frag"), "uDepth");
        project = program("fullscreen.vert", read("reproject.glsl") + read("gather.frag"), "uDepth", "uColor", "uVel");
        resolve = program("fullscreen.vert", read("combine.frag"), "uC0", "uZ0", "uC1", "uZ1", "uHudW");
        boxes = glGenBuffers();
        vao = glGenVertexArrays();
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, boxes);
        for (int i = 0; i < 3; i++) {
            glEnableVertexAttribArray(i);
            glVertexAttribPointer(i, 3, GL_FLOAT, false, 36, 12L * i);
            glVertexAttribDivisor(i, 1);
        }
    }

    private static int texture(int internal, int format, int type) {
        int tex = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, tex);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexImage2D(GL_TEXTURE_2D, 0, internal, width, height, 0, format, type, (ByteBuffer) null);
        return tex;
    }

    private static int target(int color, int z) {
        int id = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, id);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color, 0);
        if (z != 0) {
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT1, GL_TEXTURE_2D, z, 0);
            java.nio.IntBuffer draw = BufferUtils.createIntBuffer(2);
            draw.put(GL_COLOR_ATTACHMENT0).put(GL_COLOR_ATTACHMENT1).flip();
            glDrawBuffers(draw);
        }
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException("Missing frame generation target");
        return id;
    }

    static void ensure(Images a, Images b, int w, int h) {
        if (output != null && width == w && height == h) return;
        free(a, b);
        width = w;
        height = h;
        output = new Framebuffer(w, h, false);
        if (Feature.GL.on()) GL.sync();
        begin();
        try {
            init();
            glBindTexture(GL_TEXTURE_2D, output.framebufferTexture);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
            a.create();
            b.create();
        } finally { end(); }
    }

    private static void use(int fbo, int program) {
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glUseProgram(program);
        glUniform4f(glGetUniformLocation(program, "uSize"), width, height, 0, 0);
    }

    private static void sample(int number, int texture) {
        glActiveTexture(GL_TEXTURE0 + number);
        glBindTexture(GL_TEXTURE_2D, texture);
    }

    private static void uniform(int program, String name, Matrix4f m) {
        matrix.clear();
        m.store(matrix);
        matrix.flip();
        glUniformMatrix4(glGetUniformLocation(program, name), false, matrix);
    }

    static void capture(FrameGen.Camera camera, FloatBuffer entities) {
        Images i = camera.images;
        sample(0, i.color);
        glCopyTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
        sample(0, i.depth);
        glCopyTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
        use(i.motionFbo, velocity);
        glClearColor(0, 0, 0, 0);
        glClear(GL_COLOR_BUFFER_BIT);
        if (entities.position() == 0) return;
        uniform(velocity, "uM", camera.view);
        uniform(velocity, "uInvM", camera.inverse);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, boxes);
        entities.flip();
        glBufferData(GL_ARRAY_BUFFER, entities, GL_STREAM_DRAW);
        glDrawArraysInstanced(GL_TRIANGLES, 0, 36, entities.remaining() / 9);
    }

    private static void gather(FrameGen.Camera from, FrameGen.Camera to) {
        Images i = from.images;
        use(i.gatherFbo, project);
        uniform(project, "uInvMs", from.inverse);
        uniform(project, "uMt", to.view);
        glUniform4f(glGetUniformLocation(project, "uDcam"), (float) (from.x - to.x),
                (float) (from.y - to.y), (float) (from.z - to.z), (to.time - from.time) * 1.0e-9f);
        sample(0, i.depth);
        sample(1, i.color);
        sample(2, i.flow);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    static Framebuffer draw(FrameGen.Camera a, FrameGen.Camera b, FrameGen.Camera target, float progress) {
        glBindVertexArray(0);
        if (a != b) gather(a, target);
        gather(b, target);
        use(output.framebufferObject, resolve);
        glUniform4f(glGetUniformLocation(resolve, "uWeight"), a == b ? -1 : 1 - progress, progress, 0, 0);
        sample(0, a.images.projected); sample(1, a.images.z);
        sample(2, b.images.projected); sample(3, b.images.z);
        sample(4, b.images.color);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        return output;
    }

    static void begin() {
        if (Feature.GL.on()) GL.sync();
        frame = glGetInteger(GL_FRAMEBUFFER_BINDING);
        vertex = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        array = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        previous = glGetInteger(GL_CURRENT_PROGRAM);
        unit = glGetInteger(GL_ACTIVE_TEXTURE);
        for (int i = bindings.length - 1; i >= 0; i--) {
            glActiveTexture(GL_TEXTURE0 + i);
            bindings[i] = glGetInteger(GL_TEXTURE_BINDING_2D);
        }
        glPushAttrib(GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_VIEWPORT_BIT | GL_DEPTH_BUFFER_BIT);
        glViewport(0, 0, width, height);
        glDisable(GL_SCISSOR_TEST); glDisable(GL_ALPHA_TEST); glDisable(GL_DEPTH_TEST);
        glDisable(GL_STENCIL_TEST); glDisable(GL_CULL_FACE); glDisable(GL_BLEND);
        glColorMask(true, true, true, true);
        glDepthMask(false);
    }

    static void end() {
        glBindFramebuffer(GL_FRAMEBUFFER, frame);
        glUseProgram(previous);
        glBindVertexArray(vertex);
        glBindBuffer(GL_ARRAY_BUFFER, array);
        glPopAttrib();
        for (int i = 0; i < bindings.length; i++) sample(i, bindings[i]);
        glActiveTexture(unit);
    }

    private static void free(Images a, Images b) {
        if (output == null) return;
        a.close(); b.close();
        output.deleteFramebuffer();
        output = null;
    }

    static void close(Images a, Images b) {
        free(a, b);
        if (resolve != 0) glDeleteProgram(resolve);
        if (velocity != 0) glDeleteProgram(velocity);
        if (project != 0) glDeleteProgram(project);
        if (boxes != 0) glDeleteBuffers(boxes);
        if (vao != 0) glDeleteVertexArrays(vao);
        velocity = project = resolve = boxes = vao = 0;
    }
}
