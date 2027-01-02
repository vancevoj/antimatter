package rip.antimatter.gl;

import rip.antimatter.core.Feature;
import rip.antimatter.entity.Models;
import rip.antimatter.bench.Edition;
import net.minecraft.client.model.*;
import org.lwjgl.opengl.*;
import org.lwjgl.BufferUtils;
import java.nio.ByteBuffer;

/** A closed chest has a fixed lid, latch and base. Record the three rest poses
 * once per model. Keep their individual pivots for the CPU batcher's rounding. */
public final class StaticChest {
    private static final StaticChest[] saved=new StaticChest[2];
    private static long hits;
    private final ModelChest model;
    private final ModelRenderer[] parts;
    private final Shape[] shape=new Shape[3];
    private int buffer,vertices;

    private StaticChest(ModelChest chest) {
        model=chest;
        parts=new ModelRenderer[]{chest.chestLid,chest.chestKnob,chest.chestBelow};
        for (int i=0;i<3;i++) shape[i]=Models.shape(parts[i].cubeList,.0625f);
    }

    public static boolean draw(ModelChest chest) {
        if (!Feature.REPLAY_BE.on() || !Feature.GL.on() || !Feature.MODELS.on() || chest.chestLid.rotateAngleX!=0
                || !Edition.standard() || (chest.getClass()!=ModelChest.class && chest.getClass()!=ModelLargeChest.class)) return false;
        int which=chest instanceof ModelLargeChest ? 1 : 0;
        StaticChest record=saved[which];
        if (record==null) saved[which]=record=new StaticChest(chest);
        if (record.model!=chest) return false;
        chest.chestKnob.rotateAngleX=0;
        for (ModelRenderer part:record.parts) {
            if (part.isHidden || !part.showModel || part.childModels!=null || part.cubeList.size()!=1
                    || part.offsetX!=0 || part.offsetY!=0 || part.offsetZ!=0 || part.rotateAngleX!=0
                    || part.rotateAngleY!=0 || part.rotateAngleZ!=0) return false;
        }
        hits++;
        if ((!Feature.BATCH.on() || !Feature.RENDER_CORE.on()) && GLContext.getCapabilities().OpenGL15) {
            record.direct();
            return true;
        }
        Mat pose=GL.models();
        for (int i=0;i<3;i++) {
            ModelRenderer part=record.parts[i];
            float x=part.rotationPointX*.0625f,y=part.rotationPointY*.0625f,z=part.rotationPointZ*.0625f;
            pose.translate(x,y,z);
            GL.shape(record.shape[i]);
            pose.translate(-x,-y,-z);
        }
        return true;
    }

    private void direct() {
        GL.sync();
        int previous=GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        if (buffer==0) {
            for (Shape s:shape) vertices+=s.faces*4;
            ByteBuffer bytes=BufferUtils.createByteBuffer(24*vertices);
            for (int i=0;i<3;i++) {
                Shape s=shape[i];
                ModelRenderer part=parts[i];
                for (int k=0;k<s.faces*4;k++) {
                    int a=s.corner[k],n=k/4*3;
                    bytes.putFloat(s.corners[a]+part.rotationPointX*.0625f);
                    bytes.putFloat(s.corners[a+1]+part.rotationPointY*.0625f);
                    bytes.putFloat(s.corners[a+2]+part.rotationPointZ*.0625f);
                    bytes.putInt(s.texture[2*k]).putInt(s.texture[2*k+1]);
                    for (int j=0;j<3;j++) bytes.put((byte)(s.normal[n+j]*127));
                    bytes.put((byte)0);
                }
            }
            bytes.flip();
            buffer=GL15.glGenBuffers();
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,buffer);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER,bytes,GL15.GL_STATIC_DRAW);
        } else GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,buffer);
        GL11.glVertexPointer(3,GL11.GL_FLOAT,24,0L);
        GL11.glTexCoordPointer(2,GL11.GL_FLOAT,24,12L);
        GL11.glNormalPointer(GL11.GL_BYTE,24,20L);
        GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
        GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
        GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        GL11.glDrawArrays(GL11.GL_QUADS,0,vertices);
        GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
        GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,previous);
        GL.drawn();
    }
}
