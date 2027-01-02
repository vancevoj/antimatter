package rip.antimatter.modern;

import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

/**
 * Water has a face for each side of its surface. From above, the undersides of a whole section are turned away from
 * the camera, so its sorted list is kept twice: complete, and without them. The order of the others is the same.
 */
public final class Undersides {
    /** Per face: looks straight down. */
    final boolean[] down;
    public final int count;
    /** The highest of them, from the section's floor: a camera above this sees none. */
    public final float top;

    private Undersides(boolean[] down, int count, float top) {
        this.down = down;
        this.count = count;
        this.top = top;
    }

    /** The undersides of a finished translucent layer, or null when leaving them out would not help. */
    public static Undersides of(MeshData mesh, ChunkSectionLayer layer) {
        if (!FaceOrder.ordinary(mesh)) return null;
        var b = mesh.vertexBuffer().slice().order(java.nio.ByteOrder.nativeOrder());
        int faces = b.remaining() / FaceOrder.QUAD, n = 0;
        boolean[] down = new boolean[faces];
        float top = -Float.MAX_VALUE;
        for (int i = 0; i < faces; i++) {
            int p = i * FaceOrder.QUAD;
            if (FaceOrder.side(b, p) != 0) continue;
            down[i] = true;
            n++;
            for (int j = 0; j < 4; j++) top = Math.max(top, b.getFloat(p + j * FaceOrder.STRIDE + 4));
        }
        return made(down, n, top);
    }

    /** From faces already looked at: how many of them are undersides, and the highest; null when leaving them out would not help. */
    public static Undersides made(boolean[] down, int n, float top) {
        return n < 24 || n < down.length / 8 || n == down.length ? null : new Undersides(down, n, top);
    }
}
