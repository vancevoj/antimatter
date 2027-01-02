package rip.antimatter.land;

import net.minecraft.client.Minecraft;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GLContext;

import java.nio.IntBuffer;
import java.util.List;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;

/** Draws real chunks far away ({@link LandFocus}), in the depth of the land: with a program of its own, or with the one of a shader pack for terrain. */
final class LandLens {
    private static final int STRIDE = LandClose.WORDS * 4;
    private static final String FRAGMENT = "#version 120\n"
            + "uniform sampler2D gtexture, lights; uniform float cut; uniform vec3 fogColor;\n"
            + "varying vec4 paint; varying vec2 place, lit; varying float haze, fade;\n"
            + "void main(){vec4 c=texture2D(gtexture,place);\n"
            + "if(c.a<cut)discard; c*=paint; c.rgb*=texture2D(lights,lit).rgb;\n"
            + "gl_FragColor=vec4(mix(c.rgb,gl_Fog.color.rgb,haze),(cut>0.0?1.0:c.a)*fade);}\n";

    private static String vertex() {
        String depth = GLContext.getCapabilities().GL_NV_fog_distance ? "length(view.xyz)" : "abs(view.z)";
        return "#version 120\n"
                + "uniform vec4 am_realOrigin; uniform vec2 fogAt; uniform bool blendFog;\n"
                + "varying vec4 paint; varying vec2 place, lit; varying float haze, fade;\n"
                + "void main(){vec3 pos=gl_Vertex.xyz+am_realOrigin.xyz; vec4 view=gl_ModelViewMatrix*vec4(pos,1.0);\n"
                + "vec4 p=gl_ProjectionMatrix*view; float f=am_realOrigin.w*1.5+512.0;\n"
                + "p.z=((f+1.0)*p.w-2.0*f)/(f-1.0); gl_Position=p;\n"
                + "paint=gl_Color; place=gl_MultiTexCoord0.xy; lit=(gl_MultiTexCoord1.xy+8.0)/256.0;\n"
                + "float d=length(pos.xz)/am_realOrigin.w; float depth=" + depth + "/am_realOrigin.w;\n"
                + "haze=blendFog?clamp((depth-fogAt.x)/(fogAt.y-fogAt.x),0.0,1.0):smoothstep(.85,1.0,d);\n"
                + "fade=1.0-smoothstep(.91,1.0,d);}\n";
    }

    private int program, origin, cut, blendFog, fogAt, lights;
    private final IntBuffer table = BufferUtils.createIntBuffer(256);

    private void start() {
        program = LandDraw.link(vertex(), FRAGMENT);
        origin = glGetUniformLocation(program, "am_realOrigin");
        cut = glGetUniformLocation(program, "cut");
        blendFog = glGetUniformLocation(program, "blendFog");
        fogAt = glGetUniformLocation(program, "fogAt");
        int before = glGetInteger(GL_CURRENT_PROGRAM);
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program, "gtexture"), 0);
        glUniform1i(glGetUniformLocation(program, "lights"), 1);
        glUseProgram(before);
        lights = glGenTextures();
    }

    /** The program of a pack that is set now: where it wants to have the place of such a chunk, or -1 when it has none for them. */
    static int pack() {
        return glGetUniformLocation(glGetInteger(GL_CURRENT_PROGRAM), "am_realOrigin");
    }

    /**
     * @param pack  what {@link #pack} said, or -1: no pack
     * @param light the game's table of light, 16 by 16 colors
     * @return how many were drawn
     */
    int draw(Minecraft mc, LandAtlas atlas, List<LandFocus.Near> all, int part, double x, double y, double z, int range, int pack, int[] light, boolean blend, float fogStart, float fogEnd) {
        int drawn = 0, place = pack;
        boolean own = pack < 0;
        int unit = glGetInteger(GL_ACTIVE_TEXTURE_), lamp = 0, previous = glGetInteger(GL_CURRENT_PROGRAM);
        if (own) {
            if (program == 0) start();
            glUseProgram(program);
            place = origin;
            glUniform1f(cut, part == 0 ? .3F : 0);
            glUniform1i(blendFog, blend ? 1 : 0);
            glUniform2f(fogAt, fogStart, fogEnd);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            lamp = glGetInteger(GL_TEXTURE_BINDING_2D);
            glBindTexture(GL_TEXTURE_2D, lights);
            table.clear();
            for (int i = 0; i < 256; i++) table.put(light == null ? -1 : light[i]);
            table.flip();
            glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 16, 16, 0, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, table);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            atlas.blocks(mc);
        }
        GL13.glClientActiveTexture(GL13.GL_TEXTURE1);
        glEnableClientState(GL_TEXTURE_COORD_ARRAY);
        boolean culled = glIsEnabled(GL_CULL_FACE);
        glEnable(GL_CULL_FACE);
        try {
            for (LandFocus.Near n : all) {
                if (n.corners[part] == 0) continue;
                glUniform4f(place, (float) (LandKey.x(n.key) * 32 - x), (float) -y, (float) (LandKey.z(n.key) * 32 - z), range);
                glBindBuffer(GL_ARRAY_BUFFER, n.buffers[part]);
                glVertexPointer(3, GL_FLOAT, STRIDE, 0L);
                glColorPointer(4, GL_UNSIGNED_BYTE, STRIDE, 12L);
                GL13.glClientActiveTexture(GL13.GL_TEXTURE0);
                glTexCoordPointer(2, GL_FLOAT, STRIDE, 16L);
                GL13.glClientActiveTexture(GL13.GL_TEXTURE1);
                glTexCoordPointer(4, GL_SHORT, STRIDE, 24L);
                glDrawArrays(GL_QUADS, 0, n.corners[part]);
                drawn++;
            }
        } finally {
            glUniform4f(place, 0, 0, 0, 0);
            if (!culled) glDisable(GL_CULL_FACE);
            glDisableClientState(GL_TEXTURE_COORD_ARRAY);
            GL13.glClientActiveTexture(GL13.GL_TEXTURE0);
            if (own) {
                atlas.release();
                GL13.glActiveTexture(GL13.GL_TEXTURE1);
                glBindTexture(GL_TEXTURE_2D, lamp);
                GL13.glActiveTexture(unit);
                glUseProgram(previous);
            }
        }
        return drawn;
    }

    private static final int GL_ACTIVE_TEXTURE_ = GL13.GL_ACTIVE_TEXTURE;

    void close() {
        if (program == 0) return;
        glDeleteProgram(program);
        glDeleteTextures(lights);
        program = 0;
    }
}
