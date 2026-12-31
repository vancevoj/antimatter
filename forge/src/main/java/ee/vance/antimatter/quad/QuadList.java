package ee.vance.antimatter.quad;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.model.BufferBuilderModelAccess;
import ee.vance.antimatter.platform.Seam;
import net.minecraft.client.color.item.ItemColors;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.RandomAccess;

/**
 * A whole item model at once ({@code render.itemLists}): {@code ItemRenderer.renderQuadList} into vanilla's own buffer
 * in the entity format. An item in a hand is often over a hundred quads that share one colour, light and overlay, so
 * those are worked out once, the room for all vertices is reserved once, and each quad is written straight into it.
 * The bytes equal vanilla's (compared at startup over random quads and poses). Any other buffer, format or list takes
 * the usual way.
 */
public final class QuadList {
    private static final int STRIDE = 36;
    private static volatile int state; // 0 unchecked, 1 ready, -1 off
    private static final Vector3f NORMAL = new Vector3f(), POINT = new Vector3f();
    private static Thread owner;

    private QuadList() {
    }

    /** Draws the list, or returns false with nothing written. Render thread only (other threads: false). */
    public static boolean draw(PoseStack stack, VertexConsumer vc, List<BakedQuad> list, ItemStack item, int light, int overlay, ItemColors colors) {
        if (state <= 0 && !ready()) return false;
        Vector3f normal = NORMAL, point = POINT;
        if (Thread.currentThread() != owner) {
            if (!(Thread.currentThread() instanceof ee.vance.antimatter.crowd.Crew c)) return false;
            normal = c.normal;
            point = c.point;
        }
        if (vc.getClass() != BufferBuilder.class || !(list instanceof RandomAccess)) {
            return false;
        }
        return write((BufferBuilder) vc, stack.last(), list, item, light, overlay, colors, normal, point);
    }

    private static boolean write(BufferBuilder builder, PoseStack.Pose pose, List<BakedQuad> list, ItemStack item, int light, int overlay, ItemColors colors,
                                 Vector3f normal, Vector3f point) {
        BufferBuilderModelAccess b = (BufferBuilderModelAccess) builder;
        int n = list.size(), before = b.antimatter$mVertices();
        if (b.antimatter$mFormat() != DefaultVertexFormat.NEW_ENTITY || b.antimatter$mMode() != VertexFormat.Mode.QUADS || !b.antimatter$mBuilding()
                || before != 0 && b.antimatter$mElementsToFill() != 0) {
            return false;
        }
        if (n == 0) return true;
        for (int i = 0; i < n; i++) if (list.get(i).getVertices().length != 32) return false;
        boolean tint = !item.isEmpty();
        long at = b.antimatter$mBuffer().reserve(n * 4 * STRIDE);
        int lastTint = -1, abgr = -1;
        for (int i = 0; i < n; i++) {
            BakedQuad q = list.get(i);
            int argb = tint && q.isTinted() ? colors.getColor(item, q.getTintIndex()) : -1;
            if (argb != lastTint) {
                lastTint = argb;
                abgr = channel(argb >>> 16) | channel(argb >>> 8) << 8 | channel(argb) << 16 | 0xFF000000;
            }
            quad(at + (long) i * 4 * STRIDE, q, pose, argb, abgr, light, overlay, normal, point);
        }
        b.antimatter$mSetVertices(before + n * 4);
        b.antimatter$mSetVertexPointer(at + (long) (n * 4 - 1) * STRIDE);
        return true;
    }

    /** A colour channel after vanilla's trip through a fraction and back. */
    private static int channel(int c) {
        return (int) ((c & 255) / 255.0F * 255.0F) & 255;
    }

    private static void quad(long p, BakedQuad quad, PoseStack.Pose pose, int argb, int abgr, int light, int overlay, Vector3f normal, Vector3f point) {
        int[] a = quad.getVertices();
        Vec3i d = quad.getDirection().getNormal();
        pose.transformNormal((float) d.getX(), (float) d.getY(), (float) d.getZ(), normal);
        Matrix4f m = pose.pose();
        int packed = normalByte(normal.x) | normalByte(normal.y) << 8 | normalByte(normal.z) << 16;
        for (int o = 0; o < 32; o += 8, p += STRIDE) {
            m.transformPosition(Float.intBitsToFloat(a[o]), Float.intBitsToFloat(a[o + 1]), Float.intBitsToFloat(a[o + 2]), point);
            int color = abgr, lit = light;
            if (Seam.MODEL_LIGHT) {
                // NeoForge multiplies by the model's own colours and takes its own light and normals where it has them
                int c = a[o + 3];
                if (c != -1) color = own(c, argb | 0xFF000000);
                int baked = a[o + 6], nw = a[o + 7];
                if (baked != 0) lit = Math.max(light & 0xFFFF, baked & 0xFFFF) | Math.max(light >> 16 & 0xFFFF, baked >>> 16 & 0xFFFF) << 16;
                byte nx = (byte) nw, ny = (byte) (nw >> 8), nz = (byte) (nw >> 16);
                if (nx != 0 || ny != 0 || nz != 0) {
                    normal.set(nx / 127f, ny / 127f, nz / 127f);
                    normal.mul(pose.normal());
                    packed = normalByte(normal.x) | normalByte(normal.y) << 8 | normalByte(normal.z) << 16;
                }
            }
            MemoryUtil.memPutFloat(p, point.x);
            MemoryUtil.memPutFloat(p + 4, point.y);
            MemoryUtil.memPutFloat(p + 8, point.z);
            MemoryUtil.memPutInt(p + 12, color);
            MemoryUtil.memPutInt(p + 16, a[o + 4]);
            MemoryUtil.memPutInt(p + 20, a[o + 5]);
            MemoryUtil.memPutInt(p + 24, overlay);
            MemoryUtil.memPutInt(p + 28, lit);
            MemoryUtil.memPutInt(p + 32, packed);
        }
    }

    private static int own(int c, int argb) {
        int r = (int) ((float) (c & 255) / 255.0F * 1.0F * ((argb >> 16 & 255) / 255.0F) * 255.0F) & 255;
        int g = (int) ((float) (c >> 8 & 255) / 255.0F * 1.0F * ((argb >> 8 & 255) / 255.0F) * 255.0F) & 255;
        int b = (int) ((float) (c >> 16 & 255) / 255.0F * 1.0F * ((argb & 255) / 255.0F) * 255.0F) & 255;
        int a = (int) (((argb >>> 24) / 255.0F * (float) (c >>> 24 & 255) / 255.0F) * 255) & 255;
        return r | g << 8 | b << 16 | a << 24;
    }

    private static int normalByte(float v) {
        return (byte) ((int) (net.minecraft.util.Mth.clamp(v, -1.0F, 1.0F) * 127.0F) & 255) & 255;
    }

    private static synchronized boolean ready() {
        if (state != 0) return state > 0;
        if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) return false;
        try {
            String why = ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN ? "big endian platform" : null;
            if (why == null && ForeignPatches.touching("net/minecraft/client/renderer/entity/ItemRenderer", "renderQuadList") != null) why = "another mod changes how items are drawn";
            if (why == null) why = ForeignPatches.on("net/minecraft/client/renderer/block/model/BakedQuad");
            if (why == null) why = selfTest();
            if (why != null) {
                state = -1;
                Guard.disable(Feature.ITEM_LISTS, why);
                return false;
            }
            owner = Thread.currentThread();
            state = 1;
            Log.info("Whole item models: self-test matched vanilla byte for byte");
            return true;
        } catch (Throwable t) {
            state = -1;
            Guard.fail(Feature.ITEM_LISTS, t);
            return false;
        }
    }

    /** Random item models through vanilla's code and through this one, into two of vanilla's own buffers. */
    private static String selfTest() {
        Random r = new Random(20261226L);
        for (int round = 0; round < 60; round++) {
            List<BakedQuad> list = new ArrayList<>();
            for (int i = 0, n = 1 + r.nextInt(12); i < n; i++) {
                int[] v = new int[32];
                for (int o = 0; o < 32; o += 8) {
                    for (int k : new int[]{0, 1, 2, 4, 5}) v[o + k] = Float.floatToRawIntBits(r.nextFloat() * 2 - 0.5F);
                    v[o + 3] = r.nextInt(3) == 0 ? r.nextInt() : -1;
                    v[o + 6] = r.nextInt(3) == 0 ? r.nextInt() & 0x00F000F0 : 0;
                    v[o + 7] = r.nextInt(3) == 0 ? r.nextInt() & 0x00FFFFFF : 0;
                }
                list.add(new BakedQuad(v, -1, Direction.values()[r.nextInt(6)], null, r.nextBoolean()));
            }
            PoseStack s = new PoseStack();
            s.translate(r.nextFloat() * 10, r.nextFloat() * 10, r.nextFloat() * 10);
            s.mulPose(Axis.YP.rotation(r.nextFloat() * 6));
            s.mulPose(Axis.XP.rotation(r.nextFloat() * 6));
            if (round % 3 == 1) s.scale(0.5F + r.nextFloat(), 0.5F + r.nextFloat(), 1.5F);
            if (round % 3 == 2) s.scale(-1, 1, 1);
            int light = r.nextInt(16) << 4 | r.nextInt(16) << 20, overlay = r.nextInt(16) | r.nextInt(16) << 16, argb = round < 30 ? -1 : r.nextInt();
            try (ByteBufferBuilder one = new ByteBufferBuilder(4096); ByteBufferBuilder two = new ByteBufferBuilder(4096)) {
                BufferBuilder a = new BufferBuilder(one, VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY), b = new BufferBuilder(two, VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
                float fr = (argb >> 16 & 255) / 255.0F, fg = (argb >> 8 & 255) / 255.0F, fb = (argb & 255) / 255.0F;
                for (int twice = 0; twice < 2; twice++) {
                    for (BakedQuad q : list) a.putBulkData(s.last(), q, new float[]{1, 1, 1, 1}, fr, fg, fb, new int[]{light, light, light, light}, overlay, Seam.MODEL_LIGHT); // plain Minecraft leaves the model's own colours out
                    if (argb == -1) {
                        if (!write(b, s.last(), list, ItemStack.EMPTY, light, overlay, null, new Vector3f(), new Vector3f())) return "the buffer was not taken";
                    } else {
                        BufferBuilderModelAccess x = (BufferBuilderModelAccess) b;
                        int n = list.size(), before = x.antimatter$mVertices();
                        long at = x.antimatter$mBuffer().reserve(n * 4 * STRIDE);
                        int abgr = channel(argb >>> 16) | channel(argb >>> 8) << 8 | channel(argb) << 16 | 0xFF000000;
                        for (int i = 0; i < n; i++) quad(at + (long) i * 4 * STRIDE, list.get(i), s.last(), argb, abgr, light, overlay, new Vector3f(), new Vector3f());
                        x.antimatter$mSetVertices(before + n * 4);
                        x.antimatter$mSetVertexPointer(at + (long) (n * 4 - 1) * STRIDE);
                    }
                }
                try (MeshData ma = a.buildOrThrow(); MeshData mb = b.buildOrThrow()) {
                    ByteBuffer va = ma.vertexBuffer(), vb = mb.vertexBuffer();
                    if (va.remaining() != vb.remaining()) return "self-test: sizes differ";
                    for (int i = 0; i < va.remaining(); i++) if (i % STRIDE != 35 && va.get(va.position() + i) != vb.get(vb.position() + i)) return "self-test: round " + round + " byte " + i % STRIDE + " differs";
                }
            }
        }
        return null;
    }
}
