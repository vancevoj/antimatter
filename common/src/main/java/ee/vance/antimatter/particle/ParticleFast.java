package ee.vance.antimatter.particle;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.particle.BufferBuilderParticleAccess;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;

/**
 * Fast billboard particles ({@code render.particleFast}): vanilla's {@code SingleQuadParticle} builds each of a
 * particle's 4 corners with a fresh vector and writes it through five per-element calls into the particle sheet's
 * BufferBuilder. Here the same vector operations ({@code set, rotate, mul, add}, same values in the same order) feed
 * one reservation of 4 vertices written straight into vanilla's own buffer in the particle format (position, UV,
 * color bytes as {@code setColor(float...)} converts them, packed light). The first particle of a session is drawn
 * both ways into scratch buffers and compared byte for byte before the path turns on.
 */
public final class ParticleFast {
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    static final int STRIDE = 28; // DefaultVertexFormat.PARTICLE
    /** 0 unproven, 1 proven, -1 off. */
    static int state;
    public static int proofsLeft = 256;
    /** True while vanilla's own path renders the proof's reference. */
    public static boolean proving;
    public static long fast;
    public static long other;
    private static final Vector3f TMP = new Vector3f();

    private ParticleFast() {
    }

    /** The builder to write into directly, or null when vanilla's path must run. Render thread. */
    public static BufferBuilderParticleAccess target(VertexConsumer vc) {
        if (proving || !LITTLE_ENDIAN || vc.getClass() != BufferBuilder.class || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
            other++;
            return null;
        }
        BufferBuilderParticleAccess a = (BufferBuilderParticleAccess) vc;
        if (a.antimatter$pFormat() != DefaultVertexFormat.PARTICLE || a.antimatter$pMode() != VertexFormat.Mode.QUADS || !a.antimatter$pBuilding()
                || (a.antimatter$pVertices() != 0 && a.antimatter$pElementsToFill() != 0)) {
            other++;
            return null;
        }
        return a;
    }

    /** The 4 corners of {@code SingleQuadParticle.renderRotatedQuad}, in vanilla's order, written in one reservation. */
    public static void write(BufferBuilderParticleAccess a, Quaternionf q, float x, float y, float z, float size, float u0, float u1, float v0, float v1,
                             int light, float r, float g, float b, float alpha) {
        int color = ((int) (r * 255.0F) & 255) | ((int) (g * 255.0F) & 255) << 8 | ((int) (b * 255.0F) & 255) << 16 | ((int) (alpha * 255.0F) & 255) << 24;
        Vector3f t = TMP;
        ByteBufferBuilder buf = a.antimatter$pBuffer();
        long p = buf.reserve(4 * STRIDE);
        corner(p, t, q, -1.0F, -1.0F, size, x, y, z, u1, v1, color, light);
        corner(p + STRIDE, t, q, -1.0F, 1.0F, size, x, y, z, u1, v0, color, light);
        corner(p + 2 * STRIDE, t, q, 1.0F, 1.0F, size, x, y, z, u0, v0, color, light);
        corner(p + 3 * STRIDE, t, q, 1.0F, -1.0F, size, x, y, z, u0, v1, color, light);
        a.antimatter$pSetVertices(a.antimatter$pVertices() + 4);
        a.antimatter$pSetVertexPointer(p + 3 * STRIDE);
        fast++;
    }

    private static void corner(long p, Vector3f t, Quaternionf q, float xo, float yo, float size, float x, float y, float z, float u, float v, int color, int light) {
        // vanilla: new Vector3f(xOffset, yOffset, 0.0F).rotate(quaternion).mul(quadSize).add(x, y, z)
        t.set(xo, yo, 0.0F).rotate(q).mul(size).add(x, y, z);
        MemoryUtil.memPutFloat(p, t.x());
        MemoryUtil.memPutFloat(p + 4, t.y());
        MemoryUtil.memPutFloat(p + 8, t.z());
        MemoryUtil.memPutFloat(p + 12, u);
        MemoryUtil.memPutFloat(p + 16, v);
        MemoryUtil.memPutInt(p + 20, color);
        MemoryUtil.memPutInt(p + 24, light);
    }

    /** Proof outcome (see the mixin): on with a match, off for the session otherwise. */
    public static void proven(String mismatch) {
        if (mismatch == null) {
            proofsLeft--;
            if (state == 0) {
                Log.info("Fast particle path on: first particle matched vanilla byte for byte (the next 255 are checked too)");
            } else if (proofsLeft == 0) {
                Log.info("Fast particle path: 256 particles matched vanilla byte for byte");
            }
            state = 1;
        } else {
            state = -1;
            Guard.disable(Feature.PARTICLE_FAST, "proof failed: " + mismatch);
        }
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "fast particles %s: %d quads written directly, %d through vanilla's path",
                state > 0 ? "on" : state < 0 ? "off" : "unproven", fast, other);
    }
}
