package ee.vance.antimatter.gl;

/** Where the parts of a vertex are, counted in ints. -1: the vertex has no such part. */
public final class Layout {
    /** Ints per vertex; position (3 floats), color (4 bytes), texture (2 floats), light (2 shorts), normal (3 bytes). */
    public final int size, position, color, texture, light, normal;
    /** Whether all of it has the types above. Anything else goes to OpenGL unchanged. */
    public final boolean known;

    public Layout(int size, int position, int color, int texture, int light, int normal, boolean known) {
        this.size = size;
        this.position = position;
        this.color = color;
        this.texture = texture;
        this.light = light;
        this.normal = normal;
        this.known = known;
    }
}
