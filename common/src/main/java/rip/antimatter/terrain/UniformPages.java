package rip.antimatter.terrain;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import java.nio.*;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL31.*;

/** A fixed upper bound keeps the table within the minimum supported block
 * size. Each entry contains the unmodified eye and clip matrices. */
final class UniformPages {
    private static final int POINT=5,MAX=128;
    private static final FloatBuffer entries=BufferUtils.createFloatBuffer(32*MAX);
    private static int saved,previous,program,buffer;
    private static boolean active,byDraw;
    private static final int[] variants=new int[2];
    private static int batches;

    static boolean begin(String original) {
        byDraw=Feature.TERRAIN_DRAWID.on();
        if ((!Feature.TERRAIN_UBO.on() && !byDraw) || !GLContext.getCapabilities().GL_ARB_shader_draw_parameters) return false;
        program=variants[byDraw?1:0];
        if (program==0) {
            String header="#version 430 compatibility\n#extension GL_ARB_shader_draw_parameters : require\n"
                    +"layout(std140,binding=5) uniform Positions { mat4 poses[256]; };\n"
                    +"uniform int firstSection;\n";
            String source=header+original.substring(original.indexOf("uniform int radial;"));
            source=source.replace("void main(){","void main(){ int offset=(gl_BaseInstanceARB-firstSection)*2;"
                    +"mat4 transform=poses[offset]; mat4 clip=poses[offset+1];");
            if (byDraw) source=source.replace("(gl_BaseInstanceARB-firstSection)","gl_DrawIDARB");
            int shader=glCreateShader(GL_VERTEX_SHADER);
            glShaderSource(shader,source);
            glCompileShader(shader);
            int p=glCreateProgram();
            glAttachShader(p,shader); glLinkProgram(p); glDeleteShader(shader);
            if (glGetProgrami(p,GL_LINK_STATUS)==0) {
                Guard.off(byDraw?Feature.TERRAIN_DRAWID:Feature.TERRAIN_UBO,glGetProgramInfoLog(p,1024));
                glDeleteProgram(p);
                return false;
            }
            program=variants[byDraw?1:0]=p;
            if (buffer==0) buffer=glGenBuffers();
        }
        saved=GL11.glGetInteger(GL_UNIFORM_BUFFER_BINDING);
        previous=GL30.glGetInteger(GL_UNIFORM_BUFFER_BINDING,POINT);
        if (previous!=0) return false;
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program,"radial"),GLContext.getCapabilities().GL_NV_fog_distance
                && GL11.glGetInteger(34138)==34139 ? 1 : 0);
        GL30.glBindBufferBase(GL_UNIFORM_BUFFER,POINT,buffer);
        active=true;
        return true;
    }

    static int draw(FloatBuffer matrices,IntBuffer commands,int first,int end) {
        if (!active) {
            GL43.glMultiDrawArraysIndirect(GL11.GL_QUADS,16L*first,end-first,0);
            return 1;
        }
        int count=0;
        while (first<end) {
            int section=commands.get(first*4+3);
            int stop=first+1;
            entries.clear();
            if (byDraw) {
                stop=Math.min(first+MAX,end);
                for (int i=first;i<stop;i++) {
                    int src=commands.get(i*4+3)*32;
                    for (int k=0;k<32;k++) entries.put(matrices.get(src+k));
                }
            } else {
                while (stop<end && commands.get(stop*4+3)-section<MAX) stop++;
                int length=commands.get((stop-1)*4+3)-section+1;
                for (int i=0;i<length*32;i++) entries.put(matrices.get(section*32+i));
            }
            entries.clear();
            glUniform1i(glGetUniformLocation(program,"firstSection"),section);
            glBufferData(GL_UNIFORM_BUFFER,entries,GL_STREAM_DRAW);
            GL43.glMultiDrawArraysIndirect(GL11.GL_QUADS,16L*first,stop-first,0);
            first=stop;
            count++; batches++;
        }
        return count;
    }

    static boolean end() {
        if (!active) return false;
        GL30.glBindBufferBase(GL_UNIFORM_BUFFER,POINT,previous);
        glBindBuffer(GL_UNIFORM_BUFFER,saved);
        glUseProgram(0);
        active=false;
        return true;
    }
}
