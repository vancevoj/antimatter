package rip.antimatter.early;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Log;
import org.lwjgl.opengl.GLContext;
import java.nio.ByteBuffer;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

/** The context that paints the menu owns its images. A GPU query gates the filter, never the client thread. */
final class Blur {
    private static final String VERTEX = "#version 120\nvarying vec2 uv;void main(){uv=gl_Vertex.xy*.5+.5;gl_Position=gl_Vertex;}";
    private static final String PIXEL = "#version 120\nuniform sampler2D image;varying vec2 uv; uniform vec2 stepSize;"+
            "void main(){vec3 v=texture2D(image,uv).rgb*0.227027;"+
            "v+=(texture2D(image,uv+stepSize*1.384615).rgb+texture2D(image,uv-stepSize*1.384615).rgb)*0.316216;"+
            "v+=(texture2D(image,uv+stepSize*3.230769).rgb+texture2D(image,uv-stepSize*3.230769).rgb)*0.070270;"+
            "gl_FragColor=vec4(v,1.);}";
    private static final String TEST = "#version 120\nuniform sampler2D image,previous;varying vec2 uv;"+
            "void main(){if(all(equal(texture2D(image,uv),texture2D(previous,uv)))) discard;gl_FragColor=vec4(1.);}";
    private int filter, compare, query, w, h, source, other, saved, scratch, strength, step;
    private boolean failed, cached;

    private static int shader(int kind, String source) {
        int s = glCreateShader(kind);
        glShaderSource(s, source);
        glCompileShader(s);
        if (glGetShaderi(s, GL_COMPILE_STATUS) == 0) {
            String why = glGetShaderInfoLog(s, 1024);
            glDeleteShader(s);
            throw new IllegalStateException(why);
        }
        return s;
    }

    private static int link(String fragment) {
        int vs = shader(GL_VERTEX_SHADER, VERTEX), fs = 0, program = 0;
        try {
            fs = shader(GL_FRAGMENT_SHADER, fragment);
            program = glCreateProgram();
            glAttachShader(program, vs);
            glAttachShader(program, fs);
            glLinkProgram(program);
            if (glGetProgrami(program, GL_LINK_STATUS) == 0) throw new IllegalStateException(glGetProgramInfoLog(program, 1024));
            return program;
        } catch (RuntimeException ex) {
            if (program != 0) glDeleteProgram(program);
            throw ex;
        } finally {
            glDeleteShader(vs);
            if (fs != 0) glDeleteShader(fs);
        }
    }
    private int image() {
        int id = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, id);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, 33071);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, 33071);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer) null);
        return id;
    }
    private void capture(int id) {
        glBindTexture(GL_TEXTURE_2D, id);
        glCopyTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
    }
    private static void full() {
        glBegin(GL_QUADS);
        glVertex2f(-1, -1); glVertex2f(1, -1); glVertex2f(1, 1); glVertex2f(-1, 1);
        glEnd();
    }
    private void paint(int id, float x, float y) {
        glBindTexture(GL_TEXTURE_2D, id);
        glUniform2f(step, x / w, y / h);
        full();
    }
    void draw(int width, int height, int amount, boolean paused) {
        if (amount <= 0 || failed || !GLContext.getCapabilities().OpenGL20) return;
        boolean reuse = paused && Feature.BLUR_CACHE.on() && GLContext.getCapabilities().OpenGL30;
        int previous = glGetInteger(GL_CURRENT_PROGRAM);
        int unit = glGetInteger(GL_ACTIVE_TEXTURE);
        glPushAttrib(GL_ALL_ATTRIB_BITS);
        try {
            glActiveTexture(GL_TEXTURE0);
            if (w != width || h != height) {
                clearImages();
                w = width;
                h = height;
            }
            if (source == 0) {
                source = image();
                scratch = image();
            }
            if (filter == 0) {
                filter = link(PIXEL);
                step = glGetUniformLocation(filter, "stepSize");
            }
            if (reuse && other == 0) { other = image(); saved = image(); }
            if (reuse && compare == 0) {
                compare = link(TEST);
                glUseProgram(compare);
                glUniform1i(glGetUniformLocation(compare, "previous"), 1);
                query = glGenQueries();
            }
            glDisable(GL_ALPHA_TEST);
            glDisable(GL_SCISSOR_TEST);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_CULL_FACE);
            glDisable(GL_BLEND);
            glDepthMask(false);
            glViewport(0, 0, width, height);
            capture(source);
            boolean test = reuse && cached && amount == strength;
            if (test) {
                glUseProgram(compare);
                glActiveTexture(GL_TEXTURE1);
                glBindTexture(GL_TEXTURE_2D, other);
                glActiveTexture(GL_TEXTURE0);
                glColorMask(false, false, false, false);
                glBeginQuery(GL_SAMPLES_PASSED, query);
                full();
                glEndQuery(GL_SAMPLES_PASSED);
                glColorMask(true, true, true, true);
            }
            glUseProgram(filter);
            if (test) {
                // A matching frame keeps this copy. Otherwise both filter directions replace it.
                paint(saved, 0, 0);
                glBeginConditionalRender(query, GL_QUERY_WAIT);
            }
            try {
                // Increasing widths cover the gaps between taps at larger GUI scales.
                int passes = amount > 10 ? 3 : amount > 4 ? 2 : 1;
                float spacing = Math.max(.55f, amount * .39f) / (1 << (passes - 1));
                for (int i = 0; i < passes; i++) {
                    if (i > 0) capture(scratch);
                    paint(i == 0 ? source : scratch, spacing, 0);
                    capture(scratch);
                    paint(scratch, 0, spacing);
                    spacing *= 2;
                }
            } finally {
                if (test) glEndConditionalRender();
            }
            if (reuse) {
                capture(saved);
                int swap = other;
                other = source;
                source = swap;
            }
            cached = reuse;
            strength = amount;
        } catch (LinkageError | RuntimeException problem) {
            failed = true;
            Log.warn("Menu blur unavailable: " + problem);
            delete();
        } finally {
            glUseProgram(previous);
            glPopAttrib();
            glActiveTexture(unit);
        }
    }
    private void clearImages() {
        if (source != 0) glDeleteTextures(source);
        if (scratch != 0) glDeleteTextures(scratch);
        if (saved != 0) glDeleteTextures(saved);
        if (other != 0) glDeleteTextures(other);
        other = saved = source = scratch = 0;
        cached = false;
    }
    void delete() {
        clearImages();
        if (filter != 0) glDeleteProgram(filter);
        if (compare != 0) glDeleteProgram(compare);
        if (query != 0) glDeleteQueries(query);
        filter = compare = query = 0;
    }
}
