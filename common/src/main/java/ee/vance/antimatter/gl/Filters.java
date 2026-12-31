package ee.vance.antimatter.gl;

import org.lwjgl.opengl.GL11;

import java.util.Arrays;

/** The filter and edge settings of textures. They belong to the texture, but the game changes them between draws, so a draw remembers the filter it wants. */
final class Filters {
    /** Per texture: wanted filter, sent filter (small one in the upper half, large one in the lower), edges. */
    private static int[] wanted = new int[1024], sent = new int[1024];
    private static int[] edges = new int[2048];

    private Filters() {
    }

    private static boolean room(int texture) {
        if (texture <= 0 || texture > 1 << 20) return false;
        if (texture >= wanted.length) {
            int n = Math.max(texture + 1, wanted.length * 2);
            wanted = Arrays.copyOf(wanted, n);
            sent = Arrays.copyOf(sent, n);
            edges = Arrays.copyOf(edges, n * 2);
        }
        return true;
    }

    /** Notes a filter. False: send it as usual. */
    static boolean want(int texture, int name, int v) {
        if (!room(texture)) return false;
        int f = wanted[texture];
        if (f == 0) f = 9986 << 16 | 9729; // what every new texture starts with
        wanted[texture] = name == 10240 ? f & 0xFFFF0000 | v : f & 0xFFFF | v << 16;
        return true;
    }

    static int of(int texture) { return texture > 0 && texture < wanted.length ? wanted[texture] : 0; }

    /** The texture is bound to unit u. */
    static void send(int u, int texture, int f) {
        if (texture <= 0 || texture >= sent.length) return;
        int s = sent[texture];
        if (s == f) return;
        State.activeReal(u);
        if (s >>> 16 != f >>> 16) GL11.glTexParameteri(3553, 10241, f >>> 16);
        if ((s & 65535) != (f & 65535)) GL11.glTexParameteri(3553, 10240, f & 65535);
        sent[texture] = f;
    }

    /** Whether the edge setting is what it was; if not it is noted. */
    static boolean same(int texture, int name, int v) {
        if (name != 10242 && name != 10243 || !room(texture)) return false;
        int i = texture * 2 + name - 10242;
        if (edges[i] == v) return true;
        edges[i] = v;
        return false;
    }

    static void forget(int texture) {
        if (texture > 0 && texture < wanted.length) wanted[texture] = sent[texture] = edges[texture * 2] = edges[texture * 2 + 1] = 0;
    }
}
