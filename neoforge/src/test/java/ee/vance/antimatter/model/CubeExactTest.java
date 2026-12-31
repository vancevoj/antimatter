package ee.vance.antimatter.model;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import net.minecraft.util.FastColor;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.EnumSet;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cube level: the corner-once direct write equals vanilla's Cube.compile into a real BufferBuilder, byte for byte. */
class CubeExactTest {
    @Test
    void directWriteMatchesVanillaCompile() throws Exception {
        Random r = new Random(1215);
        for (int i = 0; i < 2000; i++) {
            EnumSet<Direction> faces = EnumSet.noneOf(Direction.class);
            for (Direction d : Direction.values()) {
                if (r.nextInt(5) > 0) {
                    faces.add(d);
                }
            }
            ModelPart.Cube cube = new ModelPart.Cube(r.nextInt(64), r.nextInt(64), f(r, 8), f(r, 8), f(r, 8),
                    Math.abs(f(r, 10)), Math.abs(f(r, 10)), Math.abs(f(r, 10)), r.nextBoolean() ? 0 : Math.abs(f(r, 1)), 0.0F,
                    r.nextBoolean() ? 0 : Math.abs(f(r, 1)), r.nextBoolean(), 64.0F, r.nextBoolean() ? 32.0F : 64.0F, faces);
            PoseStack s = new PoseStack();
            s.translate(f(r, 20), f(r, 20), f(r, 20));
            s.mulPose(Axis.YP.rotation(f(r, 4)));
            s.mulPose(Axis.XP.rotation(f(r, 4)));
            if (r.nextBoolean()) {
                s.scale(0.5F + r.nextFloat(), 0.5F + r.nextFloat(), 0.5F + r.nextFloat());
            } else if (r.nextBoolean()) {
                s.scale(-1.0F, -1.0F, 1.0F);
            }
            int light = r.nextInt();
            int overlay = r.nextInt();
            int color = r.nextInt();
            byte[] ref = mesh(b -> cube.compile(s.last(), b, light, overlay, color));
            CubeData d = CubeData.of(cube);
            if (faces.isEmpty()) {
                assertEquals(0, d.vertices);
                continue;
            }
            assertEquals(faces.size() * 4, d.vertices);
            assertEquals(true, d.corners <= 8, "a standard cube has at most 8 distinct corners");
            float[] cr = new float[d.corners * 3];
            Vector3f tmp = new Vector3f();
            FastModel.corners(d, s.last().pose(), cr, tmp);
            long mem = MemoryUtil.nmemAlloc((long) d.vertices * FastModel.STRIDE);
            try {
                boolean trusted = isTrusted(s.last());
                FastModel.writeDirect(d, cr, s.last().normal(), trusted, tmp, mem, FastColor.ABGR32.fromArgb32(color), overlay, light);
                byte[] fast = new byte[d.vertices * FastModel.STRIDE];
                MemoryUtil.memByteBuffer(mem, fast.length).get(fast);
                assertNull(SelfTest.compare(ref, fast, true), "cube " + i);
                // the same cube as a box: all faces, then only those that do not look away from the origin
                assertNotNull(d.box, "an ordinary cube is a box");
                int[] normals = new int[6];
                Box.normals(s.last().normal(), trusted, tmp, normals);
                long lit = overlay & 0xFFFFFFFFL | (long) light << 32;
                int abgr = FastColor.ABGR32.fromArgb32(color);
                assertEquals(mem + fast.length, d.box.write(mem, -1, s.last().pose(), normals, abgr, lit, null, new long[16], tmp));
                MemoryUtil.memByteBuffer(mem, fast.length).get(fast);
                assertNull(SelfTest.compare(ref, fast, true), "box " + i);
                Eye eye = new Eye();
                eye.look(s.last().pose());
                int seen = d.box.seen(eye), at = 0;
                byte[] left = new byte[Integer.bitCount(seen) * 4 * FastModel.STRIDE];
                assertEquals(mem + left.length, d.box.write(mem, seen, s.last().pose(), normals, abgr, lit, null, new long[16], tmp));
                MemoryUtil.memByteBuffer(mem, left.length).get(left);
                ByteBuffer all = ByteBuffer.wrap(ref).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                for (int q = 0, size = 4 * FastModel.STRIDE; q < d.polys; q++) {
                    if ((seen >> q & 1) == 0) {
                        assertTrue(back(all, q * size) < -0.29, "box " + i + ": face " + q + " can be seen");
                    } else {
                        assertNull(SelfTest.compare(java.util.Arrays.copyOfRange(ref, q * size, q * size + size), java.util.Arrays.copyOfRange(left, at, at + size), true), "box " + i + " face " + q);
                        at += size;
                    }
                }
            } finally {
                MemoryUtil.nmemFree(mem);
            }
        }
    }

    /** How far the origin is in front of the face (negative: behind it), by the order of its corners. */
    private static double back(ByteBuffer v, int at) {
        Vector3d[] p = new Vector3d[3];
        for (int k = 0; k < 3; k++) p[k] = new Vector3d(v.getFloat(at + k * 36), v.getFloat(at + k * 36 + 4), v.getFloat(at + k * 36 + 8));
        Vector3d n = new Vector3d(p[1]).sub(p[0]).cross(new Vector3d(p[2]).sub(p[0]));
        return n.length() < 1.0E-6 ? Double.NEGATIVE_INFINITY : -n.normalize().dot(p[0]);
    }

    private static boolean isTrusted(PoseStack.Pose p) throws Exception {
        var f = PoseStack.Pose.class.getDeclaredField("trustedNormals");
        f.setAccessible(true);
        return f.getBoolean(p);
    }

    private static float f(Random r, float range) {
        return (r.nextFloat() * 2 - 1) * range;
    }

    private static byte[] mesh(java.util.function.Consumer<BufferBuilder> draw) {
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(4096)) {
            BufferBuilder b = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
            draw.accept(b);
            try (MeshData md = b.build()) {
                if (md == null) {
                    return new byte[0];
                }
                ByteBuffer buf = md.vertexBuffer();
                byte[] out = new byte[buf.remaining()];
                buf.get(out);
                return out;
            }
        }
    }
}
