package ee.vance.antimatter.gl;

/** The faces of one part of a model, ready to be placed anywhere: every corner once, and which corners a face uses. */
public final class Shape {
    /** x, y, z of every corner. */
    final float[] corners;
    /** Four corners per face. */
    final int[] corner;
    /** Two texture coordinates per vertex, as bits. */
    final int[] texture;
    /** x, y, z per face, already as the bytes the game gives to OpenGL. */
    final float[] normal;
    final int faces;

    /** All as vertices: 4 per face, positions x y z u v. */
    public Shape(float[] vertices, float[] normals) {
        faces = normals.length / 3;
        normal = normals;
        corner = new int[faces * 4];
        texture = new int[faces * 8];
        float[] c = new float[faces * 12];
        int n = 0;
        for (int i = 0; i < faces * 4; i++) {
            float x = vertices[i * 5], y = vertices[i * 5 + 1], z = vertices[i * 5 + 2];
            int k = 0;
            while (k < n && (c[k * 3] != x || c[k * 3 + 1] != y || c[k * 3 + 2] != z)) k++;
            if (k == n) {
                c[n * 3] = x;
                c[n * 3 + 1] = y;
                c[n * 3 + 2] = z;
                n++;
            }
            corner[i] = k * 3;
            texture[i * 2] = Float.floatToRawIntBits(vertices[i * 5 + 3]);
            texture[i * 2 + 1] = Float.floatToRawIntBits(vertices[i * 5 + 4]);
        }
        corners = java.util.Arrays.copyOf(c, n * 3);
    }
}
