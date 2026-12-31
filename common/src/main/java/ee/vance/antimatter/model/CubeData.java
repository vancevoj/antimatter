package ee.vance.antimatter.model;

import net.minecraft.client.model.geom.ModelPart;

import java.util.Arrays;

/**
 * One cube's vertex data, read once from the game's own polygons: the distinct corner positions (already divided by 16
 * exactly as {@code Cube.compile} does per vertex), per polygon the stored normal, and per vertex its corner and UV.
 */
public final class CubeData {
    /** Marker for cubes the fast path cannot read (they render through their own compile). */
    public static final CubeData UNSUPPORTED = new CubeData(0, new float[0], 0, new float[0], new int[1], new int[0], new float[0], null);

    final int corners, polys, vertices;
    final float[] pos, normal, uv;
    final int[] start, corner;
    final Object source;
    /** Set for an ordinary box. */
    final Box box;

    private CubeData(int corners, float[] pos, int polys, float[] normal, int[] start, int[] corner, float[] uv, Object source) {
        this.corners = corners;
        this.pos = pos;
        this.polys = polys;
        this.normal = normal;
        this.start = start;
        this.corner = corner;
        this.uv = uv;
        this.source = source;
        this.vertices = start[polys];
        this.box = Box.of(polys, pos, normal, start, corner, uv);
    }

    /** Always readable on this version: the polygons are public. */
    public static Throwable unavailable() {
        return null;
    }

    static Object polygons(ModelPart.Cube cube) {
        return cube.polygons;
    }

    public static CubeData of(ModelPart.Cube cube) throws ReflectiveOperationException {
        ModelPart.Polygon[] polygons = cube.polygons;
        int total = 0;
        for (ModelPart.Polygon p : polygons) {
            if (p == null) return UNSUPPORTED;
            total += p.vertices().length;
        }
        float[] pos = new float[total * 3], normal = new float[polygons.length * 3], uv = new float[total * 2];
        int[] start = new int[polygons.length + 1], corner = new int[total];
        int corners = 0, k = 0;
        for (int i = 0; i < polygons.length; i++) {
            normal[i * 3] = polygons[i].normal().x();
            normal[i * 3 + 1] = polygons[i].normal().y();
            normal[i * 3 + 2] = polygons[i].normal().z();
            start[i] = k;
            for (ModelPart.Vertex v : polygons[i].vertices()) {
                float x = v.worldX(), y = v.worldY(), z = v.worldZ();
                int c = 0;
                while (c < corners && !(same(pos[c * 3], x) && same(pos[c * 3 + 1], y) && same(pos[c * 3 + 2], z))) c++;
                if (c == corners) {
                    corners++;
                    pos[c * 3] = x;
                    pos[c * 3 + 1] = y;
                    pos[c * 3 + 2] = z;
                }
                corner[k] = c;
                uv[k * 2] = v.u();
                uv[k * 2 + 1] = v.v();
                k++;
            }
        }
        start[polygons.length] = k;
        return new CubeData(corners, Arrays.copyOf(pos, corners * 3), polygons.length, normal, start, corner, uv, polygons);
    }

    private static boolean same(float a, float b) {
        return Float.floatToRawIntBits(a) == Float.floatToRawIntBits(b);
    }
}
