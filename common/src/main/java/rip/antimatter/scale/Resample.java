package rip.antimatter.scale;

import rip.antimatter.core.Feature;
import rip.antimatter.gl.GL;
import net.minecraft.client.shader.Framebuffer;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL20.*;

/** Contrast-adaptive sharpening of the world image. The hand and menus are composited afterwards. */
final class Resample {
    static final String VERTEX = "#version 120\nvarying vec2 uv; void main(){uv=gl_Vertex.xy*.5+.5;gl_Position=gl_Vertex;}";
    private static final String PIXEL = "#version 120\nvarying vec2 uv;uniform sampler2D image;uniform vec2 delta;uniform float lobe;\n"+
            "vec3 readAt(vec2 p){return texture2D(image,clamp(p,.5*delta,vec2(1.0)-.5*delta)).rgb;}\n"+
            "void main(){vec2 p=uv;vec3 c=readAt(p);"+
            "if(lobe!=0.){vec2 x=vec2(delta.x,0.),y=vec2(0.,delta.y);"+
            "vec3 a=readAt(p+x),b=readAt(p-x),d=readAt(p+y),e=readAt(p-y);"+
            "vec3 lo=min(min(a,b),min(d,e)),hi=max(max(a,b),max(d,e));"+
            "float w=lobe*sqrt(clamp(min(min(lo.g,c.g),1.-max(hi.g,c.g))/max(.001,hi.g),0.,1.));"+
            "c=clamp((c+w*(a+b+d+e))/(1.+4.*w),min(lo,c),max(hi,c));}"+
            "gl_FragColor=vec4(c,1.);}";
    private static int program, delta, factor;
    private Resample() {}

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

    static int link(String vertex, String fragment) {
        int vs = shader(GL_VERTEX_SHADER, vertex), fs = 0, program = 0;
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
    static void full() {
        glBegin(GL_QUADS);
        glVertex2f(-1, -1); glVertex2f(1, -1); glVertex2f(1, 1); glVertex2f(-1, 1);
        glEnd();
    }

    static void init() {
        if (program != 0) return;
        program = link(VERTEX, PIXEL);
        delta = glGetUniformLocation(program, "delta");
        factor = glGetUniformLocation(program, "lobe");
    }

    static void draw(Framebuffer input, int width, int height, float sharp) {
        if (Feature.GL.on()) GL.sync();
        int previous = glGetInteger(GL_CURRENT_PROGRAM), unit = glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE0);
        int texture = glGetInteger(GL_TEXTURE_BINDING_2D);
        glPushAttrib(GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT | GL_VIEWPORT_BIT | GL_CURRENT_BIT);
        try {
            glViewport(0, 0, width, height);
            glDisable(GL_DEPTH_TEST);
            glDepthMask(false);
            glDisable(GL_CULL_FACE);
            glDisable(GL_ALPHA_TEST);
            glDisable(GL_BLEND);
            glDisable(GL_SCISSOR_TEST);
            glColorMask(true, true, true, true);
            glUseProgram(program);
            glBindTexture(GL_TEXTURE_2D, input.framebufferTexture);
            glUniform2f(delta, 1f / input.framebufferWidth, 1f / input.framebufferHeight);
            glUniform1f(factor, sharp <= 0 ? 0 : -1f / (8 - 3 * sharp));
            full();
        } finally {
            glBindTexture(GL_TEXTURE_2D, texture);
            glUseProgram(previous);
            glPopAttrib();
            glActiveTexture(unit);
        }
    }

    static void close() {
        if (program != 0) glDeleteProgram(program);
        program = 0;
    }
}
