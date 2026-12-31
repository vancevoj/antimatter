package ee.vance.antimatter.entity;

import ee.vance.antimatter.gl.*;
import net.minecraft.client.model.*;
import net.minecraft.util.Vec3;

import java.util.List;

/** The boxes models are made of. */
public final class Models {
    private Models() {
    }

    /** The same faces TexturedQuad.draw writes: positions times scale, one direction per face. */
    public static Shape shape(List<ModelBox> boxes, float scale) {
        int n = 0;
        for (ModelBox b : boxes) n += b.quadList.length;
        float[] v = new float[n * 20], normals = new float[n * 3];
        int i = 0;
        for (ModelBox b : boxes) for (TexturedQuad q : b.quadList) {
            PositionTextureVertex[] p = q.vertexPositions;
            Vec3 a = p[1].vector3D.subtractReverse(p[0].vector3D), c = p[1].vector3D.subtractReverse(p[2].vector3D), d = c.crossProduct(a).normalize();
            int s = q.invertNormal ? -1 : 1;
            normals[i * 3] = ((int) (s * (float) d.xCoord) * 127) / 127f; // the game cuts it down to whole numbers first
            normals[i * 3 + 1] = ((int) (s * (float) d.yCoord) * 127) / 127f;
            normals[i * 3 + 2] = ((int) (s * (float) d.zCoord) * 127) / 127f;
            for (int k = 0; k < 4; k++) {
                int o = i * 20 + k * 5;
                v[o] = (float) (p[k].vector3D.xCoord * scale);
                v[o + 1] = (float) (p[k].vector3D.yCoord * scale);
                v[o + 2] = (float) (p[k].vector3D.zCoord * scale);
                v[o + 3] = p[k].texturePositionX;
                v[o + 4] = p[k].texturePositionY;
            }
            i++;
        }
        return new Shape(v, normals);
    }

    /** Turns the current matrix the way ModelRenderer does: z, then y, then x. Angles in the unit of the game's models, the half circle being pi. */
    public static void turn(Mat m, float x, float y, float z) {
        if (z != 0) Mat.rotateZ(m.m, m.p, sin(z), cos(z));
        if (y != 0) Mat.rotateY(m.m, m.p, sin(y), cos(y));
        if (x != 0) Mat.rotateX(m.m, m.p, sin(x), cos(x));
        m.version++;
    }

    // The game turns the angle into degrees and OpenGL turns it back.
    private static float sin(float a) { return Trig.sin(a * (180F / (float) Math.PI) * (Math.PI / 180)); }
    private static float cos(float a) { return Trig.cos(a * (180F / (float) Math.PI) * (Math.PI / 180)); }
}
