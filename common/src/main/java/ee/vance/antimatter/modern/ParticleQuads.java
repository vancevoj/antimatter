package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.model.BufferBuilderModelAccess;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.util.ARGB;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;
import java.util.Locale;
import java.util.function.Consumer;

/** Particles: the game's corner math, a whole layer in one block. Particles that look at the camera all share one rotation, so its four corners are turned once. The first layers are compared with the game's own, byte for byte. Render thread. */
public final class ParticleQuads {
    private static final int SIZE = 28, CHECKS = 32;
    private static final boolean LITTLE = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final Quaternionf Q = new Quaternionf();
    private static final Vector3f V = new Vector3f();
    /** The corners (1,-1) (1,1) (-1,1) (-1,-1), turned. */
    private static final float[] C = new float[12];
    private static int checked;
    private static long quads, turns;

    private ParticleQuads() {
    }

    public static boolean on() {
        return LITTLE && Feature.PARTICLE_FAST.on();
    }

    /** QuadParticleRenderState.buildLayer; false: nothing written, the game must. */
    public static boolean layer(QuadParticleRenderState.Storage s, BufferBuilder builder, Consumer<VertexConsumer> game) {
        if (checked < CHECKS || (quads & 0xfffff) < 64) check(s, game);
        return on() && write(s, builder);
    }

    private static boolean write(QuadParticleRenderState.Storage s, BufferBuilder builder) {
        BufferBuilderModelAccess b = (BufferBuilderModelAccess) builder;
        int n = s.currentParticleIndex;
        if (b.antimatter$mFormat() != DefaultVertexFormat.PARTICLE || !b.antimatter$mBuilding() || b.antimatter$mElementsToFill() != 0 || b.antimatter$mVertices() + 4L * n > 0xffffff) return false;
        if (n == 0) return true;
        long p = b.antimatter$mBuffer().reserve(n * 4 * SIZE);
        float[] f = s.floatValues, c = C;
        int[] v = s.intValues;
        int qx = 0, qy = 0, qz = 0, qw = 0; // compared bit by bit: 0 and -0 are equal numbers, but turn to different bytes
        for (int i = 0, o = 0; i < n; i++, o += 12, p += 4 * SIZE) {
            int rx = Float.floatToRawIntBits(f[o + 3]), ry = Float.floatToRawIntBits(f[o + 4]), rz = Float.floatToRawIntBits(f[o + 5]), rw = Float.floatToRawIntBits(f[o + 6]);
            if (i == 0 || rx != qx || ry != qy || rz != qz || rw != qw) {
                qx = rx;
                qy = ry;
                qz = rz;
                qw = rw;
                turn(f[o + 3], f[o + 4], f[o + 5], f[o + 6]);
                turns++;
            }
            float x = f[o], y = f[o + 1], z = f[o + 2], size = f[o + 7], u0 = f[o + 8], u1 = f[o + 9], v0 = f[o + 10], v1 = f[o + 11];
            int abgr = ARGB.toABGR(v[i * 2]), light = v[i * 2 + 1];
            corner(p, c[0] * size + x, c[1] * size + y, c[2] * size + z, u1, v1, abgr, light);
            corner(p + SIZE, c[3] * size + x, c[4] * size + y, c[5] * size + z, u1, v0, abgr, light);
            corner(p + 2 * SIZE, c[6] * size + x, c[7] * size + y, c[8] * size + z, u0, v0, abgr, light);
            corner(p + 3 * SIZE, c[9] * size + x, c[10] * size + y, c[11] * size + z, u0, v1, abgr, light);
        }
        b.antimatter$mSetVertices(b.antimatter$mVertices() + 4 * n);
        b.antimatter$mSetVertexPointer(p - SIZE);
        quads += n;
        return true;
    }

    private static void turn(float x, float y, float z, float w) {
        Q.set(x, y, z, w);
        for (int i = 0; i < 4; i++) {
            V.set(i < 2 ? 1 : -1, i == 1 || i == 2 ? 1 : -1, 0).rotate(Q);
            C[i * 3] = V.x;
            C[i * 3 + 1] = V.y;
            C[i * 3 + 2] = V.z;
        }
    }

    private static void corner(long p, float x, float y, float z, float u, float v, int abgr, int light) {
        MemoryUtil.memPutFloat(p, x);
        MemoryUtil.memPutFloat(p + 4, y);
        MemoryUtil.memPutFloat(p + 8, z);
        MemoryUtil.memPutFloat(p + 12, u);
        MemoryUtil.memPutFloat(p + 16, v);
        MemoryUtil.memPutInt(p + 20, abgr);
        MemoryUtil.memPutInt(p + 24, light);
    }

    private static void check(QuadParticleRenderState.Storage s, Consumer<VertexConsumer> game) {
        checked++;
        quads += 64;
        try (ByteBufferBuilder a = new ByteBufferBuilder(4096); ByteBufferBuilder b = new ByteBufferBuilder(4096)) {
            BufferBuilder theirs = new BufferBuilder(a, PrimitiveTopology.QUADS, DefaultVertexFormat.PARTICLE), ours = new BufferBuilder(b, PrimitiveTopology.QUADS, DefaultVertexFormat.PARTICLE);
            game.accept(theirs);
            if (!write(s, ours)) return;
            try (var m = theirs.build(); var n = ours.build()) {
                if (m == null ? n != null : n == null || !m.vertexBuffer().equals(n.vertexBuffer())) Guard.disable(Feature.PARTICLE_FAST, "a layer of particles came out different");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.PARTICLE_FAST, t);
        }
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Particles: %s, %d written, %d rotations, %d layers compared with the game's", on() ? "in one piece" : "off", quads, turns, checked);
    }
}
