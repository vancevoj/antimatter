package ee.vance.antimatter.model;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import ee.vance.antimatter.mixin.model.ModelPartAccess;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Startup proof for the fast model path: a test part tree (rotations, a mirrored grown cube, missing faces,
 * non-uniform and negative scales, an invisible part, a skipDraw part) rendered by vanilla's own per-part body
 * (pushPose, translateAndRotate, Cube.compile) and by the fast path, into vanilla BufferBuilders (direct writes)
 * and into a recording consumer (generic path), under six root poses. Every byte must match except the
 * normal's padding byte, which vanilla never writes.
 */
final class SelfTest {
    private static final int LIGHT = 0x00F000A0;
    private static final int OVERLAY = 0x000A0003;
    private static final int COLOR = 0x80FF7F3F;

    private SelfTest() {
    }

    static String run() {
        ModelPart root = tree();
        FastModel.Ctx c = new FastModel.Ctx();
        for (int pose = 0; pose < 6; pose++) {
            final int pz = pose;
            int before = c.nDirect;
            byte[] ref = mesh(b -> reference(root, stack(pz), b));
            byte[] fast = mesh(b -> FastModel.renderNow(c, root, stack(pz), b, LIGHT, OVERLAY, COLOR));
            if (c.nDirect == before) {
                return "self-test: the direct write path was not taken";
            }
            String diff = compare(ref, fast, true);
            if (diff != null) {
                return "self-test, direct writes, pose " + pose + ": " + diff;
            }
            if (Sprites.test(new Recorder()) != null) {
                before = c.nDirect;
                ref = mesh(b -> reference(root, stack(pz), Sprites.test(b)));
                fast = mesh(b -> FastModel.renderNow(c, root, stack(pz), Sprites.test(b), LIGHT, OVERLAY, COLOR));
                diff = c.nDirect == before ? "the direct write path was not taken" : compare(ref, fast, true);
                if (diff != null) {
                    return "self-test, onto a sprite, pose " + pose + ": " + diff;
                }
            }
            Recorder ra = new Recorder();
            Recorder rb = new Recorder();
            reference(root, stack(pz), ra);
            FastModel.renderNow(c, root, stack(pz), rb, LIGHT, OVERLAY, COLOR);
            if (!ra.values.equals(rb.values)) {
                return "self-test, generic consumer, pose " + pose + ": " + ra.values.size() + " vs " + rb.values.size() + " values differ";
            }
        }
        return null;
    }

    private static PoseStack stack(int variant) {
        PoseStack s = new PoseStack();
        switch (variant) {
            case 1 -> {
                s.translate(3.25F, -1.5F, 7.125F);
                s.rotateDegrees(Axis.YP, (37.0F));
                s.rotateDegrees(Axis.XP, (-12.5F));
            }
            case 2 -> {
                s.translate(-0.4F, 2.0F, 1.0F);
                s.scale(0.9375F, 1.25F, 0.75F); // untrusted normals from the root
                s.rotateDegrees(Axis.ZP, (101.0F));
            }
            case 3 -> {
                s.rotateDegrees(Axis.YP, (180.0F));
                s.scale(-1.0F, -1.0F, 1.0F); // the living entity renderer's flip
                s.translate(0.0F, -1.501F, 0.0F);
            }
            case 4 -> s.translate(1.75F, 0.0F, -0.3F); // JOML takes a shorter way for a mere move
            case 5 -> {
                s.translate(12.0F, -3.0F, 0.7F);
                s.scale(0.35F, 0.35F, 0.35F);
            }
            default -> {
            }
        }
        return s;
    }

    private static ModelPart tree() {
        EnumSet<Direction> all = EnumSet.allOf(Direction.class);
        EnumSet<Direction> some = EnumSet.of(Direction.UP, Direction.NORTH, Direction.EAST);
        ModelPart.Cube plain = new ModelPart.Cube(0, 0, -4.0F, -8.0F, -3.0F, 8.0F, 8.0F, 6.0F, 0.0F, 0.0F, 0.0F, false, 64.0F, 32.0F, all);
        ModelPart.Cube mirrored = new ModelPart.Cube(16, 8, -2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F, 0.5F, 0.25F, 0.5F, true, 64.0F, 64.0F, all);
        ModelPart.Cube partial = new ModelPart.Cube(40, 16, -1.0F, -1.0F, -1.0F, 3.0F, 2.0F, 5.0F, 0.1F, 0.0F, 0.2F, false, 128.0F, 64.0F, some);
        ModelPart.Cube flat = new ModelPart.Cube(4, 4, 0.0F, 0.0F, 0.0F, 6.0F, 0.0F, 6.0F, 0.0F, 0.0F, 0.0F, false, 32.0F, 32.0F, all);

        ModelPart deep = new ModelPart(List.of(partial, flat), Map.of());
        deep.setPos(1.0F, 2.0F, -3.0F);
        deep.setRotation(0.0F, 0.0F, 0.0F);
        deep.xScale = -1.0F;
        deep.yScale = -1.0F;
        deep.zScale = -1.0F;

        Map<String, ModelPart> armKids = new LinkedHashMap<>();
        armKids.put("deep", deep);
        ModelPart arm = new ModelPart(List.of(mirrored), armKids);
        arm.setPos(5.0F, 2.0F, 0.0F);
        arm.setRotation(-0.6F, 0.25F, 0.1F);

        ModelPart squash = new ModelPart(List.of(plain, partial), Map.of());
        squash.setPos(0.0F, 12.0F, 2.0F);
        squash.xScale = 1.1F;
        squash.yScale = 0.7F;
        squash.zScale = 1.3F;
        squash.setRotation(0.3F, 0.0F, -0.2F);

        ModelPart hidden = new ModelPart(List.of(plain), Map.of());
        hidden.visible = false;

        Map<String, ModelPart> holderKids = new LinkedHashMap<>();
        holderKids.put("inner", new ModelPart(List.of(flat), Map.of()));
        ModelPart holder = new ModelPart(List.of(plain), holderKids);
        holder.skipDraw = true;
        holder.setRotation(0.0F, 1.2F, 0.0F);

        java.util.HashMap<String, ModelPart> kids = new java.util.HashMap<>(); // vanilla's map type and order
        kids.put("arm", arm);
        kids.put("squash", squash);
        kids.put("hidden", hidden);
        kids.put("holder", holder);
        kids.put("empty", new ModelPart(List.of(), Map.of()));
        ModelPart root = new ModelPart(List.of(plain), kids);
        root.setPos(0.0F, 24.0F, 0.0F);
        root.setRotation(0.05F, -0.4F, 0.0F);
        return root;
    }

    /** Vanilla's ModelPart.render body, on vanilla's own translateAndRotate and Cube.compile. */
    private static void reference(ModelPart p, PoseStack s, VertexConsumer vc) {
        if (!p.visible) {
            return;
        }
        ModelPartAccess a = (ModelPartAccess) (Object) p;
        if (a.antimatter$cubes().isEmpty() && a.antimatter$children().isEmpty()) {
            return;
        }
        s.pushPose();
        p.translateAndRotate(s);
        if (!p.skipDraw) {
            for (ModelPart.Cube c : a.antimatter$cubes()) {
                c.compile(s.last(), vc, LIGHT, OVERLAY, COLOR);
            }
        }
        for (ModelPart child : a.antimatter$children().values()) {
            reference(child, s, vc);
        }
        s.popPose();
    }

    private static byte[] mesh(Consumer<BufferBuilder> draw) {
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(8192)) {
            BufferBuilder b = new BufferBuilder(bytes, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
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

    /** Null when equal; the padding byte at offset 35 of each 36-byte vertex is ignored when asked. */
    static String compare(byte[] a, byte[] b, boolean skipPadding) {
        if (a.length != b.length) {
            return "size " + a.length + " vs " + b.length;
        }
        if (a.length == 0) {
            return "nothing written";
        }
        for (int i = 0; i < a.length; i++) {
            if (skipPadding && i % FastModel.STRIDE == FastModel.STRIDE - 1) {
                continue;
            }
            if (a[i] != b[i]) {
                return "byte " + i + " (vertex " + i / FastModel.STRIDE + ", offset " + i % FastModel.STRIDE + "): " + a[i] + " vs " + b[i];
            }
        }
        return null;
    }

    /** Records the generic per-vertex calls bit for bit. */
    static final class Recorder implements VertexConsumer {
        final List<Integer> values = new ArrayList<>();

        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float nx, float ny, float nz) {
            for (float f : new float[]{x, y, z, u, v, nx, ny, nz}) {
                values.add(Float.floatToRawIntBits(f));
            }
            values.add(color);
            values.add(overlay);
            values.add(light);
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            throw new IllegalStateException("unexpected call");
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            throw new IllegalStateException("unexpected call");
        }

        @Override
        public VertexConsumer setColor(int color) {
            throw new IllegalStateException("unexpected call");
        }

        @Override
        public VertexConsumer setUv3(float u, float v) {
            throw new IllegalStateException("unexpected call");
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            throw new IllegalStateException("unexpected call");
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            throw new IllegalStateException("unexpected call");
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            throw new IllegalStateException("unexpected call");
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            throw new IllegalStateException("unexpected call");
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            throw new IllegalStateException("unexpected call");
        }
    }
}
