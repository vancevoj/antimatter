package rip.antimatter.terrain;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.gl.GL;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import java.nio.FloatBuffer;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL15.*;

/** Preserve each section's original matrix. The command's base instance selects it. */
final class PageMatrices {
    private static int program,buffer;
    private static FloatBuffer matrices;
    private static final String VERTEX="#version 430 compatibility\n"
            +"layout(location=12) in mat4 transform; layout(location=4) in mat4 clip;\n"
            +"uniform int radial;\n"
            +"void main(){ vec4 eye = transform * gl_Vertex;\n"
            +"gl_Position = clip * gl_Vertex;\n"
            +"gl_FogFragCoord = radial==1 ? length(eye.xyz) : abs(eye.z);\n"
            +"gl_TexCoord[0] = gl_TextureMatrix[0]*gl_MultiTexCoord0;\n"
            +"gl_TexCoord[1] = gl_TextureMatrix[1]*gl_MultiTexCoord1;\n"
            +"gl_FrontColor=gl_Color; gl_BackColor=gl_Color; }\n";

    static boolean begin(int count) {
        if ((!Feature.TERRAIN_PAGE_DRAWS.on() && !Feature.TERRAIN_UBO.on() && !Feature.TERRAIN_DRAWID.on()) || rip.antimatter.shading.Shaders.active()
                || GL11.glGetInteger(GL_CURRENT_PROGRAM)!=0 || GL11.glIsEnabled(GL11.GL_LIGHTING)) return false;
        if (program==0) {
            int shader=glCreateShader(GL_VERTEX_SHADER);
            glShaderSource(shader,VERTEX);
            glCompileShader(shader);
            int p=glCreateProgram();
            glAttachShader(p,shader);
            glLinkProgram(p);
            glDeleteShader(shader);
            if (glGetProgrami(p,GL_LINK_STATUS)==0) {
                String error=glGetProgramInfoLog(p,1024);
                glDeleteProgram(p);
                Guard.off(Feature.TERRAIN_PAGE_DRAWS,error);
                return false;
            }
            program=p;
            buffer=glGenBuffers();
        }
        if (matrices==null || matrices.capacity()<count*32) matrices=BufferUtils.createFloatBuffer(64*count);
        matrices.clear();
        return true;
    }
    static void add(float x,float y,float z) { GL.sectionMatrix(x,y,z,matrices); }
    static void upload() {
        matrices.flip();
        if (UniformPages.begin(VERTEX)) return;
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program,"radial"),GLContext.getCapabilities().GL_NV_fog_distance
                && GL11.glGetInteger(34138)==34139 ? 1 : 0);
        glBindBuffer(GL_ARRAY_BUFFER,buffer);
        glBufferData(GL_ARRAY_BUFFER,matrices,GL_STREAM_DRAW);
        for(int i=0;i<4;i++) {
            glEnableVertexAttribArray(12+i);
            glVertexAttribPointer(12+i,4,GL11.GL_FLOAT,false,128,i*16L);
            glEnableVertexAttribArray(4+i);
            glVertexAttribPointer(4+i,4,GL11.GL_FLOAT,false,128,64+i*16L);
            GL33.glVertexAttribDivisor(4+i,1);
            GL33.glVertexAttribDivisor(12+i,1);
        }
    }
    static int draw(java.nio.IntBuffer commands,int first,int end) {
        return UniformPages.draw(matrices,commands,first,end);
    }
    static void end() {
        if (UniformPages.end()) return;
        for(int i=0;i<4;i++) {
            GL33.glVertexAttribDivisor(12+i,0);
            glDisableVertexAttribArray(12+i);
            GL33.glVertexAttribDivisor(4+i,0);
            glDisableVertexAttribArray(4+i);
        }
        glUseProgram(0);
    }
}
