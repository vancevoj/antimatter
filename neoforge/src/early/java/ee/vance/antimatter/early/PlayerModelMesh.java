package ee.vance.antimatter.early;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * The vanilla player model (PlayerModel with its outer layers) as data: the same parts, boxes, texture offsets, face
 * order, corner order and normals as the game's model parts, so a posed copy writes the same vertices the game would.
 * Written from the game's model definition (HumanoidModel and PlayerModel createMesh, ModelPart.Cube), not from any mod.
 */
final class PlayerModelMesh {
    /** Part order as PlayerModel draws them: head parts, then body parts. */
    static final String[] ORDER = {"head", "body", "right_arm", "left_arm", "right_leg", "left_leg", "hat", "left_pants",
            "right_pants", "left_sleeve", "right_sleeve", "jacket"};

    record Box(float x, float y, float z, float w, float h, float d, float grow, int u, int v, boolean mirror) {
    }

    record Part(String name, float px, float py, float pz, Box box) {
    }

    final List<Part> parts = new ArrayList<>();

    /** Legs (and pants) sit at z 0.1 while standing: HumanoidModel.setupAnim sets it every frame. */
    PlayerModelMesh(boolean slim) {
        add("head", 0, 0, 0, new Box(-4, -8, -4, 8, 8, 8, 0, 0, 0, false));
        add("hat", 0, 0, 0, new Box(-4, -8, -4, 8, 8, 8, 0.5f, 32, 0, false));
        add("body", 0, 0, 0, new Box(-4, 0, -2, 8, 12, 4, 0, 16, 16, false));
        add("jacket", 0, 0, 0, new Box(-4, 0, -2, 8, 12, 4, 0.25f, 16, 32, false));
        if (slim) {
            add("left_arm", 5, 2.5f, 0, new Box(-1, -2, -2, 3, 12, 4, 0, 32, 48, false));
            add("right_arm", -5, 2.5f, 0, new Box(-2, -2, -2, 3, 12, 4, 0, 40, 16, false));
            add("left_sleeve", 5, 2.5f, 0, new Box(-1, -2, -2, 3, 12, 4, 0.25f, 48, 48, false));
            add("right_sleeve", -5, 2.5f, 0, new Box(-2, -2, -2, 3, 12, 4, 0.25f, 40, 32, false));
        } else {
            add("left_arm", 5, 2, 0, new Box(-1, -2, -2, 4, 12, 4, 0, 32, 48, false));
            add("right_arm", -5, 2, 0, new Box(-3, -2, -2, 4, 12, 4, 0, 40, 16, false));
            add("left_sleeve", 5, 2, 0, new Box(-1, -2, -2, 4, 12, 4, 0.25f, 48, 48, false));
            add("right_sleeve", -5, 2, 0, new Box(-3, -2, -2, 4, 12, 4, 0.25f, 40, 32, false));
        }
        add("left_leg", 1.9f, 12, 0.1f, new Box(-2, 0, -2, 4, 12, 4, 0, 16, 48, false));
        add("right_leg", -1.9f, 12, 0.1f, new Box(-2, 0, -2, 4, 12, 4, 0, 0, 16, false));
        add("left_pants", 1.9f, 12, 0.1f, new Box(-2, 0, -2, 4, 12, 4, 0.25f, 0, 48, false));
        add("right_pants", -1.9f, 12, 0.1f, new Box(-2, 0, -2, 4, 12, 4, 0.25f, 0, 32, false));
    }

    private void add(String name, float px, float py, float pz, Box b) {
        parts.add(new Part(name, px, py, pz, b));
    }

    Part part(String name) {
        for (Part p : parts) {
            if (p.name.equals(name)) {
                return p;
            }
        }
        throw new IllegalArgumentException(name);
    }

    /** 12 parts x 6 faces x 4 corners. */
    static final int VERTICES = 12 * 24;
    /** The entity vertex layout: position 3 floats, colour 4 bytes, uv 2 floats, overlay 2 shorts, light 2 shorts, normal 3 bytes + pad. */
    static final int STRIDE = 36;

    /** Rotation of each part in radians (x, y, z), ModelPart.translateAndRotate order (ZYX). */
    interface PartRotation {
        void of(String part, float[] xyz);
    }

    /**
     * Writes the posed model into {@code out} (VERTICES x STRIDE bytes): every part translated to its pivot, rotated,
     * its box's 6 faces in ModelPart.Cube order, positions through {@code root} (GUI space), normals through root's
     * normal matrix with z flipped (the space the real draw's normals are in).
     */
    void write(Matrix4f root, PartRotation rot, int argb, int overlayU, int overlayV, int light, ByteBuffer out) {
        float[] xyz = new float[3];
        Matrix4f m = new Matrix4f();
        Matrix3f nm = new Matrix3f();
        Vector3f t = new Vector3f(), n = new Vector3f();
        out.clear();
        for (String name : ORDER) {
            Part p = part(name);
            rot.of(name, xyz);
            m.set(root).translate(p.px / 16f, p.py / 16f, p.pz / 16f);
            if (xyz[0] != 0 || xyz[1] != 0 || xyz[2] != 0) {
                m.rotate(new Quaternionf().rotationZYX(xyz[2], xyz[1], xyz[0]));
            }
            m.normal(nm);
            cube(p.box, m, nm, argb, overlayU, overlayV, light, out, t, n);
        }
        out.flip();
    }

    private static void cube(Box b, Matrix4f m, Matrix3f nm, int argb, int ou, int ov, int light, ByteBuffer out, Vector3f t, Vector3f n) {
        float x0 = b.x - b.grow, y0 = b.y - b.grow, z0 = b.z - b.grow;
        float x1 = b.x + b.w + b.grow, y1 = b.y + b.h + b.grow, z1 = b.z + b.d + b.grow;
        if (b.mirror) {
            float tmp = x1;
            x1 = x0;
            x0 = tmp;
        }
        float[][] c = {{x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}};
        // ModelPart.Cube's vertex7 .. vertex6 named by index: 7 = c0, 0 = c1, 1 = c2, 2 = c3, 3 = c4, 4 = c5, 5 = c6, 6 = c7.
        float u = b.u, v = b.v, w = b.w, h = b.h, d = b.d;
        float f4 = u, f5 = u + d, f6 = u + d + w, f7 = u + d + w + w, f8 = u + d + w + d, f9 = u + d + w + d + w;
        float f10 = v, f11 = v + d, f12 = v + d + h;
        // DOWN, UP, WEST, NORTH, EAST, SOUTH with their corners and uv boxes and normals (before mirroring).
        face(out, m, nm, new float[][]{c[5], c[4], c[0], c[1]}, f5, f10, f6, f11, b.mirror, 0, -1, 0, argb, ou, ov, light, t, n);
        face(out, m, nm, new float[][]{c[2], c[3], c[7], c[6]}, f6, f11, f7, f10, b.mirror, 0, 1, 0, argb, ou, ov, light, t, n);
        face(out, m, nm, new float[][]{c[0], c[4], c[7], c[3]}, f4, f11, f5, f12, b.mirror, -1, 0, 0, argb, ou, ov, light, t, n);
        face(out, m, nm, new float[][]{c[1], c[0], c[3], c[2]}, f5, f11, f6, f12, b.mirror, 0, 0, -1, argb, ou, ov, light, t, n);
        face(out, m, nm, new float[][]{c[5], c[1], c[2], c[6]}, f6, f11, f8, f12, b.mirror, 1, 0, 0, argb, ou, ov, light, t, n);
        face(out, m, nm, new float[][]{c[4], c[5], c[6], c[7]}, f8, f11, f9, f12, b.mirror, 0, 0, 1, argb, ou, ov, light, t, n);
    }

    /**
     * ModelPart.Polygon: corners get (u1, v0), (u0, v0), (u0, v1), (u1, v1) over a 64 x 64 skin; a mirrored box reverses
     * the corner order and flips the normal's x.
     */
    private static void face(ByteBuffer out, Matrix4f m, Matrix3f nm, float[][] corners, float u0, float v0, float u1, float v1,
                             boolean mirror, float nx, float ny, float nz, int argb, int ou, int ov, int light, Vector3f t, Vector3f n) {
        float[][] uv = {{u1, v0}, {u0, v0}, {u0, v1}, {u1, v1}};
        if (mirror) {
            float[][] rc = new float[4][];
            float[][] ruv = new float[4][];
            for (int i = 0; i < 4; i++) {
                rc[i] = corners[3 - i];
                ruv[i] = uv[3 - i];
            }
            corners = rc;
            uv = ruv;
            nx = -nx;
        }
        n.set(nx, ny, nz);
        nm.transform(n);
        n.normalize();
        for (int i = 0; i < 4; i++) {
            m.transformPosition(corners[i][0] / 16f, corners[i][1] / 16f, corners[i][2] / 16f, t);
            out.putFloat(t.x).putFloat(t.y).putFloat(t.z);
            out.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb).put((byte) (argb >>> 24));
            out.putFloat(uv[i][0] / 64f).putFloat(uv[i][1] / 64f);
            out.putShort((short) ou).putShort((short) ov);
            out.putShort((short) (light & 0xFFFF)).putShort((short) (light >>> 16));
            // The real draw's normals are in its pose space, before its ModelViewMat's z flip (diag(1, 1, -1), measured
            // on the large test modpack's live title): the shader lights them unchanged, so z is flipped back here.
            out.put(normalByte(n.x)).put(normalByte(n.y)).put(normalByte(-n.z)).put((byte) 0);
        }
    }

    /** BufferBuilder.normalIntValue: (byte) (int) (clamp(v, -1, 1) * 127). */
    private static byte normalByte(float v) {
        return (byte) (int) (Math.max(-1f, Math.min(1f, v)) * 127.0F);
    }
}
