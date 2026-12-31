package ee.vance.antimatter.model;

import net.minecraft.client.model.geom.ModelPart;
import org.joml.Vector3f;

import java.lang.reflect.Field;

/**
 * One cube's vertex data, read once from vanilla's own polygons: the distinct corner positions (already divided by
 * 16 exactly as {@code Cube.compile} does per vertex), per polygon the stored normal, and per vertex its corner and UV.
 * Corners are shared by identity of vanilla's {@code Vertex.pos} objects, so a standard cube has 8 corners for 24
 * vertices; anything built differently still works (each distinct position object is one corner).
 */
public final class CubeData {
    /** Marker for cubes the fast path cannot read (they render through their own compile). */
    public static final CubeData UNSUPPORTED = new CubeData();

    final int corners;
    final float[] pos;
    final int polys;
    final float[] normal;
    final int[] start;
    final int[] corner;
    final float[] uv;
    final int vertices;
    /** The cube's polygon array this was read from (another mod's mutable accessor may replace it). */
    final Object source;
    /** Set for an ordinary box. */
    final Box box;

    private CubeData() {
        box = null;
        corners = polys = vertices = 0;
        pos = normal = uv = new float[0];
        start = corner = new int[1];
        source = null;
    }

    private CubeData(int corners, float[] pos, int polys, float[] normal, int[] start, int[] corner, float[] uv, Object source) {
        this.source = source;
        this.corners = corners;
        this.pos = pos;
        this.polys = polys;
        this.normal = normal;
        this.start = start;
        this.corner = corner;
        this.uv = uv;
        this.vertices = start[polys];
        this.box = Box.of(polys, pos, normal, start, corner, uv);
    }

    private static final Field POLYGONS;
    private static final Field VERTICES;
    private static final Field NORMAL;
    private static final Field POS;
    private static final Field U;
    private static final Field V;
    private static final Throwable FAILURE;

    static {
        Field polygons = null, vertices = null, normal = null, pos = null, u = null, v = null;
        Throwable failure = null;
        try {
            ClassLoader cl = ModelPart.class.getClassLoader();
            polygons = ModelPart.Cube.class.getDeclaredField("polygons");
            Class<?> poly = Class.forName("net.minecraft.client.model.geom.ModelPart$Polygon", false, cl);
            Class<?> vert = Class.forName("net.minecraft.client.model.geom.ModelPart$Vertex", false, cl);
            vertices = poly.getDeclaredField("vertices");
            normal = poly.getDeclaredField("normal");
            pos = vert.getDeclaredField("pos");
            u = vert.getDeclaredField("u");
            v = vert.getDeclaredField("v");
            for (Field f : new Field[]{polygons, vertices, normal, pos, u, v}) {
                f.setAccessible(true);
            }
        } catch (Throwable t) {
            failure = t;
        }
        POLYGONS = polygons;
        VERTICES = vertices;
        NORMAL = normal;
        POS = pos;
        U = u;
        V = v;
        FAILURE = failure;
    }

    /** Null when vanilla's cube internals can be read on this runtime, else the reason. */
    public static Throwable unavailable() {
        return FAILURE;
    }

    /** The cube's current polygon array (identity is what matters), or null when unreadable. */
    static Object polygons(ModelPart.Cube cube) {
        try {
            return FAILURE != null ? null : POLYGONS.get(cube);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /** Reads a cube; {@link #UNSUPPORTED} when its polygons are not the plain vanilla layout. */
    public static CubeData of(ModelPart.Cube cube) throws ReflectiveOperationException {
        if (FAILURE != null) {
            return UNSUPPORTED;
        }
        Object[] polygons = (Object[]) POLYGONS.get(cube);
        if (polygons == null) {
            return UNSUPPORTED;
        }
        int polys = polygons.length;
        int total = 0;
        for (Object p : polygons) {
            if (p == null) {
                return UNSUPPORTED;
            }
            Object[] vs = (Object[]) VERTICES.get(p);
            if (vs == null) {
                return UNSUPPORTED;
            }
            total += vs.length;
        }
        Vector3f[] seen = new Vector3f[total];
        float[] pos = new float[total * 3];
        int corners = 0;
        float[] normal = new float[polys * 3];
        int[] start = new int[polys + 1];
        int[] corner = new int[total];
        float[] uv = new float[total * 2];
        int k = 0;
        for (int i = 0; i < polys; i++) {
            Object p = polygons[i];
            Vector3f n = (Vector3f) NORMAL.get(p);
            if (n == null) {
                return UNSUPPORTED;
            }
            normal[i * 3] = n.x;
            normal[i * 3 + 1] = n.y;
            normal[i * 3 + 2] = n.z;
            start[i] = k;
            for (Object vx : (Object[]) VERTICES.get(p)) {
                if (vx == null) {
                    return UNSUPPORTED;
                }
                Vector3f at = (Vector3f) POS.get(vx);
                if (at == null) {
                    return UNSUPPORTED;
                }
                int c = -1;
                for (int j = 0; j < corners; j++) {
                    if (seen[j] == at) {
                        c = j;
                        break;
                    }
                }
                if (c < 0) {
                    c = corners++;
                    seen[c] = at;
                    // the same float division vanilla does per vertex
                    pos[c * 3] = at.x() / 16.0F;
                    pos[c * 3 + 1] = at.y() / 16.0F;
                    pos[c * 3 + 2] = at.z() / 16.0F;
                }
                corner[k] = c;
                uv[k * 2] = U.getFloat(vx);
                uv[k * 2 + 1] = V.getFloat(vx);
                k++;
            }
        }
        start[polys] = k;
        float[] tight = new float[corners * 3];
        System.arraycopy(pos, 0, tight, 0, tight.length);
        return new CubeData(corners, tight, polys, normal, start, corner, uv, polygons);
    }
}
