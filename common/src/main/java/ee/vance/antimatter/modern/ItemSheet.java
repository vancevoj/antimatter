package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.model.BufferBuilderModelAccess;
import ee.vance.antimatter.mixin.model.PoseAccess;
import ee.vance.antimatter.model.Box;
import ee.vance.antimatter.model.Eye;
import ee.vance.antimatter.platform.Seam;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Math;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/**
 * The faces of one item model as plain numbers ({@code render.itemLists}): the whole item is written with one
 * reservation, five writes per vertex, and colour, light and normals worked out once. Where the camera is known, faces
 * that show it their back are left out: the game's item materials never draw those.
 *
 * <p>Every model proves itself before it is used: it is written in random poses, tints and light by the game's own code
 * and by this one, and any difference (faces of other mods with colours or normals of their own) leaves it to the game.
 * All fields are final, so any core may use a sheet another one made; made twice it is the same.
 */
public final class ItemSheet {
    /** Written by the game, face by face. */
    private static final ItemSheet NONE = new ItemSheet(new BakedQuad[0]);
    private static final int STRIDE = 36;
    /** A model has to come up this often before the work pays: some mods make a new one in every frame. */
    private static final int USES = 4;
    private static final int[] SIDE = new int[6];

    static {
        for (Direction d : Direction.values()) SIDE[d.ordinal()] = d.getAxis().ordinal() * 2 + (d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 0 : 1);
    }

    final int faces;
    /** Faces in a row with the same materials: where each run ends, and the material without and with glint. */
    final int[] ends;
    final RenderType[] plain, glint;
    /** All its item materials leave out faces that look away. */
    final boolean culls;
    /** The crowd may write it at once, without and with glint. */
    final boolean plainNow, glintNow;
    /** Per face 12 numbers of its corners; texture places; side, tint and light of its own; the plane it lies in and its reach (0: always drawn). */
    private final float[] at, plane;
    private final long[] uv;
    private final byte[] side, glow;
    private final int[] tint;

    private static volatile int state; // 0 unchecked, 1 ready, -1 off
    private static boolean gameThread;
    private static final AtomicInteger made = new AtomicInteger(), refused = new AtomicInteger(), madeFaces = new AtomicInteger();
    private static final LongAdder items = new LongAdder(), written = new LongAdder(), away = new LongAdder();

    private ItemSheet(BakedQuad[] quads) {
        int n = faces = quads.length;
        at = new float[n * 12];
        plane = new float[n * 5];
        uv = new long[n * 4];
        side = new byte[n];
        glow = new byte[n];
        tint = new int[n];
        List<Integer> end = new ArrayList<>();
        List<RenderType> a = new ArrayList<>(), b = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            BakedQuad q = quads[i];
            BakedQuad.MaterialInfo m = q.materialInfo();
            for (int k = 0; k < 4; k++) {
                Vector3fc p = q.position(k);
                at[i * 12 + k * 3] = p.x();
                at[i * 12 + k * 3 + 1] = p.y();
                at[i * 12 + k * 3 + 2] = p.z();
                uv[i * 4 + k] = q.packedUV(k); // u low, v high: the order they have in the buffer
            }
            side[i] = (byte) SIDE[q.direction().ordinal()];
            glow[i] = (byte) m.lightEmission();
            tint[i] = m.isTinted() ? m.tintIndex() : -1;
            plane(i);
            if (i == 0 || a.getLast() != m.itemRenderType() || b.getLast() != m.itemGlintRenderType()) {
                if (i > 0) end.add(i);
                a.add(m.itemRenderType());
                b.add(m.itemGlintRenderType());
            }
        }
        if (n > 0) end.add(n);
        ends = end.stream().mapToInt(i -> i).toArray();
        plain = a.toArray(new RenderType[0]);
        glint = b.toArray(new RenderType[0]);
        boolean all = true, now = true, shiny = true;
        for (int i = 0; i < plain.length; i++) {
            all &= plain[i].nonOitPipeline.isCull() && glint[i].nonOitPipeline.isCull();
            now &= Hand.now(plain[i]);
            shiny &= Hand.now(glint[i]);
        }
        culls = all;
        plainNow = now;
        glintNow = shiny;
    }

    /** The plane by the order of the corners, as the graphics card decides which side is the front. Left empty for a face that is not flat. */
    private void plane(int i) {
        Vector3f a = corner(i, 0), b = corner(i, 1), c = corner(i, 2), d = corner(i, 3);
        Vector3f one = b.sub(a, new Vector3f()).cross(c.sub(a, new Vector3f())), two = c.sub(a, new Vector3f()).cross(d.sub(a, new Vector3f()));
        if (!(one.length() > 1.0E-7F) || !(two.length() > 1.0E-7F)) return;
        one.normalize();
        two.normalize();
        if (!(one.dot(two) > 0.99999F)) return;
        float w = one.dot(a);
        if (!(Math.abs(one.dot(d) - w) < 1.0E-4F)) return;
        plane[i * 5] = one.x;
        plane[i * 5 + 1] = one.y;
        plane[i * 5 + 2] = one.z;
        plane[i * 5 + 3] = w;
        plane[i * 5 + 4] = Math.abs(one.x) + Math.abs(one.y) + Math.abs(one.z);
    }

    private Vector3f corner(int i, int k) {
        return new Vector3f(at[i * 12 + k * 3], at[i * 12 + k * 3 + 1], at[i * 12 + k * 3 + 2]);
    }

    // ---------------------------------------------------------------- finding it

    /** The faces without blending of an item model, or null: the game's way. */
    static ItemSheet solid(ItemQuads quads) {
        ItemSheet s = quads.antimatter$solid;
        if (s == null) {
            if (!Feature.ITEM_LISTS.on() || state <= 0 && !ready() || ++quads.antimatter$uses < USES) return null;
            quads.antimatter$solid = s = make(quads.solid());
        }
        return s == NONE || !Feature.ITEM_LISTS.on() ? null : s;
    }

    /** The blended ones. */
    static ItemSheet blended(ItemQuads quads) {
        ItemSheet s = quads.antimatter$blended;
        if (s == null) {
            if (!Feature.ITEM_LISTS.on() || state <= 0 && !ready() || ++quads.antimatter$uses < USES) return null;
            quads.antimatter$blended = s = make(quads.translucent());
        }
        return s == NONE || !Feature.ITEM_LISTS.on() ? null : s;
    }

    /** A block model that is drawn as a thing (item frames, blocks in a cart or in hands): its faces in the order the game writes them. */
    static ItemSheet block(BlockStateModelPart part) {
        if (part.getClass() != SimpleModelWrapper.class) return null;
        QuadCollection quads = ((SimpleModelWrapper) part).quads();
        ItemSheet s = quads.antimatter$whole;
        if (s == null) {
            if (!Feature.ITEM_LISTS.on() || state <= 0 && !ready() || ++quads.antimatter$uses < USES) return null;
            List<BakedQuad> all = new ArrayList<>();
            for (Direction d : Direction.values()) all.addAll(part.getQuads(d));
            all.addAll(part.getQuads(null));
            quads.antimatter$whole = s = make(all);
        }
        return s == NONE || !Feature.ITEM_LISTS.on() ? null : s;
    }

    private static ItemSheet make(List<BakedQuad> quads) {
        try {
            ItemSheet s = new ItemSheet(quads.toArray(new BakedQuad[0]));
            String why = null;
            for (int i = 0; i < s.ends.length; i++) if (s.plain[i].format() != DefaultVertexFormat.ENTITY || s.glint[i].format() != DefaultVertexFormat.ENTITY) why = "another vertex format";
            if (why == null) why = s.prove(quads, 2, new Random(quads.size() * 31L + 7));
            if (why == null) {
                made.incrementAndGet();
                madeFaces.addAndGet(s.faces);
                return s;
            }
            if (refused.incrementAndGet() <= 3) Log.info("Item model with " + quads.size() + " faces stays with the game: " + why);
        } catch (Throwable t) {
            Guard.fail(Feature.ITEM_LISTS, t);
        }
        return NONE;
    }

    // ---------------------------------------------------------------- writing it

    /** What one core needs while writing. */
    static final class Pen {
        private final int[] normals = new int[6];
        private final Vector3f tmp = new Vector3f();
        private PoseStack.Pose ready;
        private final Eye eye = new Eye();

        /** A new item: its pose is looked at once for all runs. {@code looking}: the camera is where the pose has its origin. */
        void begin(PoseStack.Pose pose, boolean looking) {
            ready = pose;
            Box.normals(pose.normal(), ((PoseAccess) (Object) pose).antimatter$trusted(), tmp, normals);
            if (looking) eye.look(pose.pose());
            else eye.nobody();
        }
    }

    /** The faces {@code from} to {@code to} into the game's own buffer in the entity format. False: nothing was written. */
    boolean write(BufferBuilder builder, Pen pen, int from, int to, int light, int overlay, int[] tints) {
        BufferBuilderModelAccess b = (BufferBuilderModelAccess) (Object) builder;
        int before = b.antimatter$mVertices();
        if (b.antimatter$mFormat() != DefaultVertexFormat.ENTITY || !b.antimatter$mBuilding() || before != 0 && b.antimatter$mElementsToFill() != 0) return false;
        ByteBufferBuilder bytes = b.antimatter$mBuffer();
        int room = (to - from) * 4 * STRIDE;
        long start = bytes.reserve(room), p = start;
        Matrix4f m = pen.ready.pose();
        boolean shorter = (m.properties() & (Matrix4fc.PROPERTY_IDENTITY | Matrix4fc.PROPERTY_TRANSLATION)) != 0;
        float m00 = m.m00(), m10 = m.m10(), m20 = m.m20(), m30 = m.m30(), m01 = m.m01(), m11 = m.m11(), m21 = m.m21(), m31 = m.m31(), m02 = m.m02(), m12 = m.m12(), m22 = m.m22(), m32 = m.m32();
        float ex = pen.eye.x, ey = pen.eye.y, ez = pen.eye.z, scale = pen.eye.scale, far = pen.eye.far;
        int tinted = -1, glowing = 0;
        long color = color(-1), lit = overlay & 0xFFFFFFFFL | (long) light << 32;
        float[] at = this.at, plane = this.plane;
        long[] uv = this.uv;
        for (int i = from; i < to; i++) {
            int k = i * 5;
            if (plane[k] * ex + plane[k + 1] * ey + plane[k + 2] * ez - scale * plane[k + 3] < far * plane[k + 4]) continue; // never true without a camera (NaN)
            if (tint[i] != tinted) {
                tinted = tint[i];
                color = color(tinted >= 0 && tinted < tints.length ? tints[tinted] : -1);
            }
            if (glow[i] != glowing) {
                glowing = glow[i];
                lit = overlay & 0xFFFFFFFFL | (long) LightCoordsUtil.lightCoordsWithEmission(light, glowing) << 32;
            }
            int normal = pen.normals[side[i]];
            for (int c = i * 12, t = i * 4, e = t + 4; t < e; c += 3, t++, p += STRIDE) {
                float x = at[c], y = at[c + 1], z = at[c + 2], u, v, w;
                if (shorter) { // JOML goes a shorter way then
                    Vector3f o = m.transformPosition(x, y, z, pen.tmp);
                    u = o.x;
                    v = o.y;
                    w = o.z;
                } else {
                    u = Math.fma(m00, x, Math.fma(m10, y, Math.fma(m20, z, m30)));
                    v = Math.fma(m01, x, Math.fma(m11, y, Math.fma(m21, z, m31)));
                    w = Math.fma(m02, x, Math.fma(m12, y, Math.fma(m22, z, m32)));
                }
                MemoryUtil.memPutFloat(p, u);
                MemoryUtil.memPutFloat(p + 4, v);
                MemoryUtil.memPutLong(p + 8, Float.floatToRawIntBits(w) & 0xFFFFFFFFL | color);
                MemoryUtil.memPutLong(p + 16, uv[t]);
                MemoryUtil.memPutLong(p + 24, lit);
                MemoryUtil.memPutInt(p + 32, normal);
            }
        }
        int size = (int) (p - start), n = size / STRIDE;
        if (size < room) bytes.writeOffset -= room - size;
        items.increment();
        written.add(n >> 2);
        if (size < room) away.add(to - from - (n >> 2));
        if (n == 0) return true;
        b.antimatter$mSetVertices(before + n);
        b.antimatter$mSetVertexPointer(p - STRIDE);
        return true;
    }

    private static final Pen GAME = new Pen();

    /** An item the game thread writes: true when it was written here. All faces, whoever looks from wherever. */
    public static boolean draw(ItemFeatureRenderer.Submit item, RenderTypeFeatureRenderer<?> buffers) {
        ItemQuads of = item.antimatter$of;
        if (of == null || !gameThread && state != 0 || item.foilType() == ItemStackRenderState.FoilType.SPECIAL) return false;
        ItemSheet s = item.quads() == of.solid() ? solid(of) : item.quads() == of.translucent() ? blended(of) : null;
        if (s == null) return false;
        RenderType[] types = item.foilType() == ItemStackRenderState.FoilType.NONE ? s.plain : s.glint;
        GAME.begin(item.pose(), false);
        for (int i = 0, from = 0; i < types.length; from = s.ends[i++]) {
            VertexConsumer to = buffers.getVertexBuilder(types[i]);
            if (to instanceof BufferBuilder b && s.write(b, GAME, from, s.ends[i], item.lightCoords(), item.overlayCoords(), item.tintLayers())) continue;
            if (i == 0) return false;
            throw new IllegalStateException("another buffer in the middle of an item");
        }
        return true;
    }

    /** As it stands in the upper half of the second long of a vertex. */
    private static long color(int argb) {
        return (long) ARGB.toABGR(ARGB.scaleRGB(argb, 255)) << 32;
    }

    // ---------------------------------------------------------------- the proof

    private static final ThreadLocal<ByteBufferBuilder[]> SCRATCH = ThreadLocal.withInitial(() -> new ByteBufferBuilder[]{new ByteBufferBuilder(16384), new ByteBufferBuilder(16384)});

    /** Null when the game's own code writes the same bytes. */
    private String prove(List<BakedQuad> quads, int rounds, Random r) {
        ByteBufferBuilder[] two = SCRATCH.get();
        QuadInstance instance = new QuadInstance();
        Pen pen = new Pen();
        int most = 0;
        for (int i = 0; i < faces; i++) most = java.lang.Math.max(most, tint[i] + 1);
        for (int round = 0; round < rounds; round++) {
            PoseStack.Pose pose = pose(r, round);
            int light = LightCoordsUtil.pack(r.nextInt(16), r.nextInt(16)), overlay = r.nextInt(16) | r.nextInt(16) << 16;
            int[] tints = new int[r.nextInt(3) == 0 ? most / 2 : most];
            for (int i = 0; i < tints.length; i++) tints[i] = r.nextInt();
            BufferBuilder game = new BufferBuilder(two[0], PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY), ours = new BufferBuilder(two[1], PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
            instance.setLightCoords(light);
            instance.setOverlayCoords(overlay);
            for (BakedQuad q : quads) {
                BakedQuad.MaterialInfo m = q.materialInfo();
                int t = m.isTinted() ? m.tintIndex() : -1;
                instance.setColor(t >= 0 && t < tints.length ? tints[t] : -1);
                game.putBakedQuad(pose, q, instance);
            }
            pen.begin(pose, false);
            int middle = r.nextInt(faces + 1);
            boolean taken = write(ours, pen, 0, middle, light, overlay, tints) && write(ours, pen, middle, faces, light, overlay, tints);
            try (var a = game.build(); var b = ours.build()) {
                if (!taken) return "the buffer was not taken";
                if (a == null || b == null) return a == b ? null : "one is empty";
                var x = a.vertexBuffer();
                var y = b.vertexBuffer();
                if (x.remaining() != y.remaining()) return "another size";
                for (int i = 0, n = x.remaining(); i < n; i++) {
                    if (i % STRIDE != STRIDE - 1 && x.get(x.position() + i) != y.get(y.position() + i)) return "byte " + i % STRIDE + " of vertex " + i / STRIDE + " differs"; // the last byte is never written
                }
            }
        }
        return null;
    }

    private static PoseStack.Pose pose(Random r, int kind) {
        PoseStack s = new PoseStack();
        if (kind % 8 != 7) s.translate(r.nextFloat() * 90 - 45, r.nextFloat() * 90 - 45, r.nextFloat() * 90 - 45);
        if (kind % 8 != 6 && kind % 8 != 7) s.rotate(new Quaternionf().rotationZYX(r.nextFloat() * 6, r.nextFloat() * 6, r.nextFloat() * 6));
        switch (kind % 8) {
            case 1 -> s.scale(0.5F + r.nextFloat(), 0.5F + r.nextFloat(), 1.5F);
            case 2 -> s.scale(-1, 1, 1);
            case 3 -> s.scale(0.3F, 0.3F, 0.3F);
            case 4 -> s.mulPose(new Matrix4f().translate(0.1F, 0.2F, 0.3F).rotateX(1).scale(0.4F, 0.4F, 0.7F));
            default -> {
            }
        }
        return s.last();
    }

    private static synchronized boolean ready() {
        if (state != 0) return state > 0;
        try {
            String why = ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN ? "big endian platform" : null;
            if (why == null) why = foreign("com/mojang/blaze3d/vertex/VertexConsumer", Set.of("putBakedQuad", "addVertex"));
            if (why == null) why = foreign("com/mojang/blaze3d/vertex/BufferBuilder", Set.of("putBakedQuad", "addVertex", "beginVertex", "endLastVertex", "reserve"));
            // Fabric API adds faces of its own kind to an item right there: next to mods that use them the game thread's items stay the game's.
            String own = ForeignPatches.text(ForeignPatches.hits("net/minecraft/client/renderer/feature/ItemFeatureRenderer", Set.of("prepareMainSubmit", "prepareSubmit", "buildGroup", "getLayerColorSafe")));
            gameThread = own == null;
            if (why == null && own != null) Log.info("Items the game thread draws are written by the game: " + own);
            state = why == null ? 1 : -1;
            if (why != null) Guard.disable(Feature.ITEM_LISTS, "another mod changes how items are written: " + why);
            return why == null;
        } catch (Throwable t) {
            state = -1;
            Guard.fail(Feature.ITEM_LISTS, t);
            return false;
        }
    }

    private static String foreign(String type, Set<String> methods) {
        List<ForeignPatches.Hit> hits = new java.util.ArrayList<>(ForeignPatches.hits(type, methods)); // without a loader it is an empty list nobody may change
        hits.removeIf(h -> Seam.knownPatch(h.mixin())); // the loader's own library: every model proves its bytes anyway
        return ForeignPatches.text(hits);
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Items in one piece: %s, %d models (%d faces) proven byte for byte, %d stay with the game; %d written, %d faces, %d left out because they look away",
                !Feature.ITEM_LISTS.on() ? "off" : state > 0 ? "on" : "idle", made.get(), madeFaces.get(), refused.get(), items.sum(), written.sum(), away.sum());
    }
}
