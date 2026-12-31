package ee.vance.antimatter.quad;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Vec3i;
import net.minecraft.util.FastColor;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Fast baked quad emission ({@code render.quadFast}): items (hand, item entities, frames), block models drawn by
 * block entities and entities, and the vanilla terrain mesher all emit baked quads through
 * {@code VertexConsumer.putBulkData}, whose default copies every vertex through a stack-allocated byte buffer, reads it
 * back field by field and allocates a vector per vertex (plus two arrays per quad for the short overloads).
 *
 * <p>Here the same arithmetic runs straight on the quad's int array: the same float expressions in the same order,
 * NeoForge's baked light and baked normal rules, the same transform calls and the same 11-argument {@code addVertex}
 * per vertex, so every value handed to the consumer is bit for bit vanilla's. Used only for consumers whose class
 * keeps every default involved (no override of {@code putBulkData}, {@code applyBakedLighting} or
 * {@code applyBakedNormals}), on little endian platforms (vanilla reads the copy in native order).
 */
public final class QuadFast {
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static volatile int state; // 0 unchecked, 1 ready, -1 off
    public static long fast;
    public static long slow;

    private static final ClassValue<Boolean> PLAIN = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                Class<?> pose = PoseStack.Pose.class;
                Method[] ms = {
                        type.getMethod("putBulkData", pose, BakedQuad.class, float.class, float.class, float.class, float.class, int.class, int.class),
                        type.getMethod("putBulkData", pose, BakedQuad.class, float.class, float.class, float.class, float.class, int.class, int.class, boolean.class),
                        type.getMethod("putBulkData", pose, BakedQuad.class, float[].class, float.class, float.class, float.class, float.class, int[].class, int.class, boolean.class),
                        type.getMethod("applyBakedLighting", int.class, ByteBuffer.class),
                        type.getMethod("applyBakedNormals", Vector3f.class, ByteBuffer.class, org.joml.Matrix3f.class)};
                for (Method m : ms) {
                    if (!m.getDeclaringClass().isInterface()) {
                        return false; // the consumer class replaces part of the default path
                    }
                }
                return true;
            } catch (Throwable t) {
                return false;
            }
        }
    };

    private QuadFast() {
    }

    /** True when {@link #put} may replace the default {@code putBulkData} for this consumer. */
    public static boolean usable(VertexConsumer vc) {
        if (state <= 0 && !ready()) {
            return false;
        }
        if (PLAIN.get(vc.getClass())) {
            return true;
        }
        slow++;
        return false;
    }

    /**
     * The default 10-argument {@code putBulkData}. {@code brightness} and {@code lightmap} may be null for the short
     * overloads (all 1.0 and all {@code light}).
     */
    public static void put(VertexConsumer vc, PoseStack.Pose pose, BakedQuad quad, float[] brightness, float red, float green, float blue,
                           float alpha, int[] lightmap, int light, int overlay, boolean readAlpha) {
        int[] a = quad.getVertices();
        Vec3i vec3i = quad.getDirection().getNormal();
        Matrix4f m = pose.pose();
        Vector3f normal = pose.transformNormal((float) vec3i.getX(), (float) vec3i.getY(), (float) vec3i.getZ(), new Vector3f());
        int j = a.length / 8;
        int k = (int) (alpha * 255.0F);
        Vector3f p = new Vector3f();
        for (int l = 0; l < j; l++) {
            int o = l * 8;
            float x = Float.intBitsToFloat(a[o]);
            float y = Float.intBitsToFloat(a[o + 1]);
            float z = Float.intBitsToFloat(a[o + 2]);
            int c = a[o + 3];
            float b = brightness == null ? 1.0F : brightness[l];
            float f3;
            float f4;
            float f5;
            if (readAlpha) {
                float f6 = (float) (c & 255);
                float f7 = (float) (c >> 8 & 255);
                float f8 = (float) (c >> 16 & 255);
                f3 = f6 * b * red;
                f4 = f7 * b * green;
                f5 = f8 * b * blue;
            } else {
                f3 = b * red * 255.0F;
                f4 = b * green * 255.0F;
                f5 = b * blue * 255.0F;
            }
            int vertexAlpha = readAlpha && ee.vance.antimatter.platform.Seam.MODEL_LIGHT ? (int) ((alpha * (float) (c >>> 24 & 255) / 255.0F) * 255) : k;
            int color = FastColor.ARGB32.color(vertexAlpha, (int) f3, (int) f4, (int) f5);
            // NeoForge applyBakedLighting: per channel max of the given light and the quad's own
            int packed = lightmap == null ? light : lightmap[l];
            int baked = ee.vance.antimatter.platform.Seam.MODEL_LIGHT ? a[o + 6] : 0;
            int bl = Math.max(packed & 0xFFFF, baked & 0xFFFF);
            int sl = Math.max(packed >> 16 & 0xFFFF, baked >>> 16 & 0xFFFF);
            int lightOut = bl | sl << 16;
            float u = Float.intBitsToFloat(a[o + 4]);
            float v = Float.intBitsToFloat(a[o + 5]);
            m.transformPosition(x, y, z, p);
            // NeoForge applyBakedNormals: a baked normal replaces the face normal from here on
            int nw = ee.vance.antimatter.platform.Seam.MODEL_LIGHT ? a[o + 7] : 0;
            byte nx = (byte) nw;
            byte ny = (byte) (nw >> 8);
            byte nz = (byte) (nw >> 16);
            if (nx != 0 || ny != 0 || nz != 0) {
                normal.set(nx / 127f, ny / 127f, nz / 127f);
                normal.mul(pose.normal());
            }
            vc.addVertex(p.x(), p.y(), p.z(), color, u, v, overlay, lightOut, normal.x(), normal.y(), normal.z());
        }
        fast++;
    }

    private static synchronized boolean ready() {
        if (state != 0) {
            return state > 0;
        }
        try {
            String why = !LITTLE_ENDIAN ? "big endian platform" : QuadSelfTest.run();
            if (why != null) {
                state = -1;
                Guard.disable(Feature.QUAD_FAST, why);
                return false;
            }
            state = 1;
            Log.info("Fast baked quad path on: self-test matched vanilla bit for bit");
            return true;
        } catch (Throwable t) {
            state = -1;
            Guard.fail(Feature.QUAD_FAST, t);
            return false;
        }
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "fast baked quads %s: %d quads fast, %d through a consumer with its own path",
                state > 0 ? "on" : state < 0 ? "off" : "idle", fast, slow);
    }
}
