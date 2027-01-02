package rip.antimatter.scale;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.frame.GpuTimer;
import rip.antimatter.gl.GL;
import net.minecraft.client.Minecraft;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.LWJGLException;
import org.lwjgl.opengl.Display;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

/** Present an extra turn during a slow tick or entity loop. Never interrupt a GPU-bound frame. */
public final class PresentPoint {
    private static final String LAYERS = "#version 120\nvarying vec2 uv;uniform sampler2D world,finished,turned;"+
            "void main(){vec3 w=texture2D(world,uv).rgb,v=texture2D(finished,uv).rgb,t=texture2D(turned,uv).rgb;"+
            "float k=clamp(dot(v,w)/max(dot(w,w),.0001),.55,1.);"+
            "float keep=smoothstep(.012,.06,length(v-k*w));"+
            "gl_FragColor=vec4(mix(v+(t-w)*k,v,keep),1.);}";
    private static int width, height, world, finished, shader, counter;
    private static long due, period, points, start;
    private static boolean split, armed;

    private PresentPoint() {}

    private static int copy(int texture) {
        int old = glGetInteger(GL_TEXTURE_BINDING_2D);
        if (texture == 0) {
            texture = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, texture);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glCopyTexImage2D(GL_TEXTURE_2D, 0, GL_RGB8, 0, 0, width, height, 0);
        } else {
            glBindTexture(GL_TEXTURE_2D, texture);
            glCopyTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
        }
        glBindTexture(GL_TEXTURE_2D, old);
        return texture;
    }

    static void world(int w, int h) {
        if (!FrameGen.running()) return;
        if (width != w || height != h) { close(); width = w; height = h; }
        world = copy(world);
        split = true;
    }

    public static void ready() {
        if (!Feature.DRC_POINTS.on() || !split || !FrameGen.running()) { clear(); return; }
        if (Feature.GL.on()) GL.sync();
        finished = copy(finished);
        int hz = Display.getDesktopDisplayMode().getFrequency();
        period = 1000000000L / (hz >= 24 && hz <= 1000 ? hz : 60);
        due = System.nanoTime() + period;
        armed = GpuTimer.lastGpuTime() < period * .8;
        split = false;
    }

    static void entity() {
        if ((++counter & 31) == 0) tick();
    }

    public static void start() {
        if (armed) start = System.nanoTime();
    }

    public static void tick() {
        if (!armed || !Feature.DRC_POINTS.on()) return;
        long now = System.nanoTime();
        if (now < due || now - start < period * .8) return;
        if (Display.getWidth() != width || Display.getHeight() != height) { clear(); return; }
        due = System.nanoTime() + period;
        try {
            WarpPass.begin();
            try {
                Framebuffer frame = FrameGen.turn(Minecraft.getMinecraft());
                if (frame == null) return;
                if (shader == 0) {
                    shader = Resample.link(Resample.VERTEX, LAYERS);
                    glUseProgram(shader);
                    glUniform1i(glGetUniformLocation(shader, "world"), 0);
                    glUniform1i(glGetUniformLocation(shader, "finished"), 1);
                    glUniform1i(glGetUniformLocation(shader, "turned"), 2);
                }
                glBindFramebuffer(GL_FRAMEBUFFER, 0);
                glViewport(0, 0, width, height);
                glUseProgram(shader);
                glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, world);
                glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, finished);
                glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, frame.framebufferTexture);
                Resample.full();
                Display.swapBuffers();
                points++;
            } finally { WarpPass.end(); }
        } catch (LWJGLException | RuntimeException | LinkageError t) {
            clear();
            Guard.fail(Feature.DRC_POINTS, "extra display update", t);
        }
    }

    static void clear() { split = armed = false; }
    static void close() {
        clear();
        if (shader != 0) glDeleteProgram(shader);
        if (world != 0) glDeleteTextures(world);
        if (finished != 0) glDeleteTextures(finished);
        shader = world = finished = 0;
    }
}
