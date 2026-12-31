package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.lwjgl.system.MemoryUtil;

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
        int faces = mesh.drawState().vertexCount() / 4, kinds = FaceOrder.kinds(mesh, layer), corner = layer.vertexBufferBakedFaceSize() / 4, n = 0;
        if (kinds < 0) return null;
        long at = MemoryUtil.memAddress(mesh.vertexBuffer()), table = at + faces * 32L;
        float[] high = new float[kinds];
        for (int i = 0; i < kinds; i++) {
            long q = table + (long) i * corner * 4;
            if (FaceOrder.side(q, corner) != 0) {
                high[i] = Float.NaN;
                continue;
            }
            float y = -Float.MAX_VALUE;
            for (int v = 0; v < 4; v++, q += corner) y = Math.max(y, MemoryUtil.memGetFloat(q + 4));
            high[i] = y;
        }
        boolean[] down = new boolean[faces];
        float top = -Float.MAX_VALUE;
        for (int i = 0; i < faces; i++) {
            long f = at + i * 32L;
            int kind = MemoryUtil.memGetInt(f + 20);
            if (kind < 0 || kind >= kinds) return null;
            float y = high[kind];
            if (Float.isNaN(y)) continue;
            down[i] = true;
            n++;
            top = Math.max(top, y + ((MemoryUtil.memGetInt(f) >> 8 & 255) - 7) / 15.0F);
        }
        return made(down, n, top);
    }

    /** From faces already looked at: how many of them are undersides, and the highest; null when leaving them out would not help. */
    public static Undersides made(boolean[] down, int n, float top) {
        return n < 24 || n < down.length / 8 || n == down.length ? null : new Undersides(down, n, top);
    }
}
