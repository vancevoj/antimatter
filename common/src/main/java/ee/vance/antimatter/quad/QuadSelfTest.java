package ee.vance.antimatter.quad;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Startup proof for the fast baked quad path: random quads (with and without baked light and baked normals, odd
 * vertex colors) under random poses (scaled, mirrored), every overload's arguments, through vanilla's default
 * {@code putBulkData} and through {@link QuadFast#put}, into a recording consumer. Every value must match bit for bit.
 */
public final class QuadSelfTest {
    private QuadSelfTest() {
    }

    public static String run() {
        Random r = new Random(20261215L);
        for (int i = 0; i < 400; i++) {
            int[] v = new int[32];
            for (int k = 0; k < 4; k++) {
                int o = k * 8;
                v[o] = Float.floatToRawIntBits(r.nextFloat() * 2 - 0.5F);
                v[o + 1] = Float.floatToRawIntBits(r.nextFloat());
                v[o + 2] = Float.floatToRawIntBits(r.nextFloat() * 3 - 1);
                v[o + 3] = r.nextInt();
                v[o + 4] = Float.floatToRawIntBits(r.nextFloat());
                v[o + 5] = Float.floatToRawIntBits(r.nextFloat());
                v[o + 6] = (i & 1) == 0 ? 0 : r.nextInt() & 0x00F000F0;
                v[o + 7] = (i & 2) == 0 ? 0 : r.nextInt() & 0x00FFFFFF;
            }
            BakedQuad q = new BakedQuad(v, r.nextInt(3) - 1, Direction.values()[r.nextInt(6)], null, r.nextBoolean());
            PoseStack s = new PoseStack();
            s.translate(r.nextFloat() * 10, r.nextFloat() * 10, r.nextFloat() * 10);
            s.mulPose(Axis.YP.rotation(r.nextFloat() * 6));
            s.mulPose(Axis.XP.rotation(r.nextFloat() * 6));
            switch (i % 3) {
                case 1 -> s.scale(0.5F + r.nextFloat(), 0.5F + r.nextFloat(), 1.5F);
                case 2 -> s.scale(-1, 1, 1);
                default -> {
                }
            }
            float[] br = {r.nextFloat(), r.nextFloat(), r.nextFloat(), r.nextFloat()};
            int[] lm = {r.nextInt(), r.nextInt(), r.nextInt(), r.nextInt()};
            float red = r.nextFloat();
            float green = r.nextFloat();
            float blue = r.nextFloat();
            float alpha = 1.0F;
            int light = r.nextInt();
            int overlay = r.nextInt();
            boolean ra = r.nextBoolean();
            PoseStack.Pose pose = s.last();
            Rec a = new Rec();
            Rec b = new Rec();
            a.putBulkData(pose, q, br, red, green, blue, lm, overlay, ra);
            QuadFast.put(b, pose, q, br, red, green, blue, alpha, lm, 0, overlay, ra);
            if (!a.out.equals(b.out)) {
                return "self-test: 10-argument quad " + i + " differs";
            }
            a = new Rec();
            b = new Rec();
            a.putBulkData(pose, q, red, green, blue, light, overlay);
            QuadFast.put(b, pose, q, null, red, green, blue, alpha, null, light, overlay, false);
            if (!a.out.equals(b.out)) {
                return "self-test: 8-argument quad " + i + " differs";
            }
            a = new Rec();
            b = new Rec();
            a.putBulkData(pose, q, new float[]{1, 1, 1, 1}, red, green, blue, new int[]{light, light, light, light}, overlay, true);
            QuadFast.put(b, pose, q, null, red, green, blue, alpha, null, light, overlay, true);
            if (!a.out.equals(b.out)) {
                return "self-test: 9-argument quad " + i + " differs";
            }
        }
        return null;
    }

    /** Keeps every default method; records the per-vertex calls bit for bit. */
    static final class Rec extends ee.vance.antimatter.plain.NewStyle {
        final List<Integer> out = new ArrayList<>();

        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float nx, float ny, float nz) {
            for (float f : new float[]{x, y, z, u, v, nx, ny, nz}) {
                out.add(Float.floatToRawIntBits(f));
            }
            out.add(color);
            out.add(overlay);
            out.add(light);
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            throw new IllegalStateException();
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            throw new IllegalStateException();
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            throw new IllegalStateException();
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            throw new IllegalStateException();
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            throw new IllegalStateException();
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            throw new IllegalStateException();
        }
    }
}
