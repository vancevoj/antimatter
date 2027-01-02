package rip.antimatter.terrain;

import rip.antimatter.core.Feature;
import java.nio.ByteBuffer;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL31.*;
import org.lwjgl.opengl.GLContext;

/** Reuse one transfer buffer. Orphan only the staging store, never a page still being drawn. */
final class Transfer {
    private static int staging, head;
    private static final int CAPACITY = 4*1024*1024;

    static void send(long destination, ByteBuffer data,boolean solid) {
        if (solid && Feature.DIRECT_SOLIDS.on() && !Feature.TERRAIN_STAGED.on() && GLContext.getCapabilities().OpenGL30) {
            ByteBuffer mapped = org.lwjgl.opengl.GL30.glMapBufferRange(GL_ARRAY_BUFFER,destination,data.remaining(),
                    org.lwjgl.opengl.GL30.GL_MAP_WRITE_BIT|org.lwjgl.opengl.GL30.GL_MAP_INVALIDATE_RANGE_BIT,null);
            if (mapped!=null) {
                mapped.put(data.duplicate());
                if (glUnmapBuffer(GL_ARRAY_BUFFER)) return;
            }
        }
        if (!Feature.TERRAIN_STAGED.on() || !GLContext.getCapabilities().OpenGL31 || data.remaining()>CAPACITY) {
            glBufferSubData(GL_ARRAY_BUFFER,destination,data);
            return;
        }
        if (staging==0) { staging=glGenBuffers(); head=CAPACITY; }
        glBindBuffer(GL_COPY_READ_BUFFER,staging);
        if (head+data.remaining()>CAPACITY) {
            glBufferData(GL_COPY_READ_BUFFER,CAPACITY,GL_STREAM_DRAW);
            head=0;
        }
        glBufferSubData(GL_COPY_READ_BUFFER,head,data);
        glCopyBufferSubData(GL_COPY_READ_BUFFER,GL_ARRAY_BUFFER,head,destination,data.remaining());
        head+=data.remaining();
        glBindBuffer(GL_COPY_READ_BUFFER,0);
    }
}
