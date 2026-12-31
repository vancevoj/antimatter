package ee.vance.antimatter.model;

import org.joml.Matrix4f;

/**
 * Where the camera is in the space of a thing whose pose has the camera at its origin, to leave out faces that show it
 * their back. Everything is kept times the determinant of the pose: that needs no division and no inverse, and its sign
 * turns the faces of mirrored things around by itself, as the graphics card sees them.
 */
public final class Eye {
    /** How far (in blocks) behind a face the camera must be. The picture sways a little when walking. */
    private static final float MARGIN = 0.3F;
    public float x, y, z, scale;
    /** A face with the normal n (length 1, by the order of its corners) and n * corner = w looks away when n * (x, y, z) - scale * w is below this times |n.x| + |n.y| + |n.z|. */
    public float far = Float.NaN;

    /** Nobody is known to look: no face looks away. */
    public void nobody() {
        x = y = z = scale = 0;
        far = Float.NaN;
    }

    public void look(Matrix4f m) {
        float a = m.m00(), b = m.m10(), c = m.m20(), d = m.m01(), e = m.m11(), f = m.m21(), g = m.m02(), h = m.m12(), i = m.m22(), tx = -m.m30(), ty = -m.m31(), tz = -m.m32();
        float ca = e * i - f * h, cb = f * g - d * i, cc = d * h - e * g;
        float cd = c * h - b * i, ce = a * i - c * g, cf = b * g - a * h;
        float cg = b * f - c * e, ch = c * d - a * f, ci = a * e - b * d;
        scale = a * ca + b * cb + c * cc;
        x = ca * tx + cd * ty + cg * tz;
        y = cb * tx + ce * ty + ch * tz;
        z = cc * tx + cf * ty + ci * tz;
        // how long a face's normal gets on its way to the world, at most
        far = -MARGIN * (float) Math.sqrt(Math.max(ca * ca + cd * cd + cg * cg, Math.max(cb * cb + ce * ce + ch * ch, cc * cc + cf * cf + ci * ci)));
    }
}
