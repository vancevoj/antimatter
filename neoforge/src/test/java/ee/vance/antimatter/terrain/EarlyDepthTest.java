package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import ee.vance.antimatter.core.Feature;
import net.neoforged.neoforge.client.GlStateBackup;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class EarlyDepthTest {
    private static Matrix4f lens(float fov) {
        return new Matrix4f().perspective((float) Math.toRadians(fov), 16f / 9, 0.05f, 1024);
    }

    @Test
    void requiresOriginalPerspectiveAndOpaqueState() {
        assertFalse(Feature.TERRAIN_EARLY_DEPTH.defaultOn);
        assertTrue(EarlyDepth.perspective(lens(70).translate(.1f, -.2f, .03f).rotateXYZ(.2f, .8f, -.4f)));
        assertFalse(EarlyDepth.perspective(lens(70).m02(.1f)));
        assertFalse(EarlyDepth.perspective(lens(70).m32(.1f)));
        assertFalse(EarlyDepth.perspective(lens(70).m12(Float.NaN)));
        assertFalse(EarlyDepth.perspective(new Matrix4f().ortho(-1, 1, -1, 1, .05f, 1024)));
        var state = new GlStateBackup();
        state.depthEnabled = state.depthMask = true;
        state.depthFunc = 515;
        state.stencilFail = state.stencilZPass = state.stencilZFail = 7680;
        assertTrue(EarlyDepth.opaque(state));
        state.blendEnabled = true;
        assertFalse(EarlyDepth.opaque(state));
        state.blendEnabled = false;
        state.depthMask = false;
        assertFalse(EarlyDepth.opaque(state));
        state.depthMask = true;
        state.depthFunc = 519;
        assertFalse(EarlyDepth.opaque(state));
        state.depthFunc = 515;
        state.stencilZPass++;
        assertFalse(EarlyDepth.opaque(state));
    }

    private static String source(String name) {
        try (var stream = EarlyDepthTest.class.getResourceAsStream("/assets/minecraft/shaders/" + name)) {
            assertNotNull(stream, name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void checkCompiledSourceAfterImports() {
        var preprocessor = new GlslPreprocessor() {
            @Override public String applyImport(boolean relative, String name) {
                return source("include/" + name);
            }
        };
        String vertex = String.join("", preprocessor.process(source("core/rendertype_solid.vsh")));
        String fragment = String.join("", preprocessor.process(source("core/rendertype_solid.fsh")));
        assertTrue(EarlyDepth.originalSolid(vertex, fragment));
        assertFalse(EarlyDepth.originalSolid(vertex + " ", fragment));
        assertFalse(EarlyDepth.originalSolid(vertex, fragment + " "));
    }

    private static final class Scene {
        final EarlyDepth plan = new EarlyDepth();
        final int[] x, y, z, sections, counts;
        final boolean[] known;
        final float[] bounds;
        int[] starts, lengths;

        Scene(int... distances) {
            int n = distances.length;
            x = new int[n];
            y = new int[n];
            z = new int[n];
            sections = new int[n];
            counts = new int[n];
            known = new boolean[n];
            bounds = new float[n * 6];
            starts = new int[]{0};
            lengths = new int[]{n};
            for (int i = 0; i < n; i++) {
                sections[i] = i;
                counts[i] = 1;
                known[i] = true;
                z[i] = -distances[i] - 16;
                Arrays.fill(bounds, i * 6 + 3, i * 6 + 6, 16);
            }
        }

        boolean update(Matrix4f m, double cx, double cy, double cz, boolean rebuilt) {
            return plan.update(m, cx, cy, cz, rebuilt, sections.length, starts.length, starts, lengths,
                    sections, counts, x, y, z, known, bounds);
        }
    }

    @Test
    void nearerSolidsCoverFartherOnesButTiesAndBatchOrderStayStable() {
        Scene scene = new Scene(112, 64, 32, 32, 16, 160, 144, 128, 24);
        scene.starts = new int[]{0, 4};
        scene.lengths = new int[]{4, 5};
        assertTrue(scene.update(lens(70), 8, 8, 0, true));
        // Three walls touch one another at the end of the second page. Their relative order is fixed.
        assertArrayEquals(new int[]{2, 3, 1, 0, 4, 8, 5, 6, 7}, Arrays.copyOf(scene.plan.order, 9));
        // A ray hits all four front faces in batch one. The equal depth pair retains the last color.
        for (int pass = 0; pass < 2; pass++) {
            int nearest = Integer.MAX_VALUE, shaded = 0, last = -1;
            for (int i = 0; i < 4; i++) {
                int pos = pass == 0 ? i : scene.plan.order[i];
                int distance = -scene.z[pos] - 16;
                if (distance <= nearest) {
                    shaded++;
                    nearest = distance;
                    last = pos;
                }
            }
            assertEquals(3, last);
            assertEquals(pass == 0 ? 4 : 2, shaded);
        }
        assertFalse(scene.update(lens(70), 8, 8, 1, false));
        // Beyond the cache radius, the recomputed order is still identical. No upload.
        assertFalse(scene.update(lens(70), 8, 8, 3, false));
        assertTrue(scene.update(new Matrix4f(), 8, 8, 0, false));
        assertNull(scene.plan.order);
    }

    @Test
    void staleAndUnknownBoundsCannotCarryDepthDecisions() {
        Scene scene = new Scene(96, 64, 32);
        scene.known[1] = false;
        assertFalse(scene.update(lens(70), 8, 8, 0, true));
        scene.known[1] = true;
        scene.bounds[6] = Float.NaN;
        assertFalse(scene.update(lens(70), 8, 8, 0, true));
        scene.bounds[6] = 0;
        scene.counts[1] = 2;
        assertFalse(scene.update(lens(70), 8, 8, 0, true));
        scene.counts[1] = 1;
        scene.x[1] = 112;
        assertTrue(scene.update(lens(45), 8, 8, 0, true));
        assertTrue(scene.plan.outside[1]);
        assertTrue(scene.update(lens(110), 8, 8, 0, false));
        assertFalse(scene.plan.outside[1]);
        assertTrue(scene.update(lens(110), -300, 8, 0, false));
        assertTrue(scene.plan.outside[1]);
        assertTrue(scene.plan.clear());
        assertNull(scene.plan.order);
    }

    @Test
    void everyCachedSkipHasASeparatingPlaneAndEveryInversionHasADepthGap() {
        Random random = new Random(64522);
        final int n = 128;
        Scene scene = new Scene(new int[n]);
        int[] rank = new int[n];
        double[] low = new double[n], high = new double[n];
        int skipped = 0, moved = 0;
        for (int trial = 0; trial < 64; trial++) {
            int cx = 29_999_600, cy = 70, cz = -29_999_600;
            for (int i = 0; i < n; i++) {
                scene.x[i] = cx + random.nextInt(-12, 13) * 16;
                scene.y[i] = cy + random.nextInt(-5, 6) * 16;
                scene.z[i] = cz - random.nextInt(2, 19) * 16;
            }
            float yaw = random.nextFloat() - 0.5f;
            assertTrue(scene.update(lens(70).rotateY(yaw), cx, cy, cz, true));
            Matrix4f m = lens(70.25f).translate(.1f, -.1f, .1f).rotateY(yaw + .005f);
            assertFalse(scene.update(m, cx + 1, cy - 1, cz + 1, false));
            Arrays.fill(rank, -1);
            for (int at = 0; at < n; at++) {
                int i = scene.plan.order[at];
                assertEquals(-1, rank[i]);
                rank[i] = at;
                int planes = 15;
                low[i] = Double.POSITIVE_INFINITY;
                high[i] = Double.NEGATIVE_INFINITY;
                for (int corner = 0; corner < 8; corner++) {
                    var p = new Vector4f(scene.x[i] - cx - 1 + (corner & 1) * 16,
                            scene.y[i] - cy + 1 + (corner & 2) * 8, scene.z[i] - cz - 1 + (corner & 4) * 4, 1).mul(m);
                    if (p.x >= -p.w) planes &= ~1;
                    if (p.x <= p.w) planes &= ~2;
                    if (p.y >= -p.w) planes &= ~4;
                    if (p.y <= p.w) planes &= ~8;
                    double depth = p.w > 0 ? Math.max(0, (1 + p.z / (double) p.w) * 0.5) : 0;
                    low[i] = Math.min(low[i], depth);
                    high[i] = Math.max(high[i], depth);
                }
                if (scene.plan.outside[i]) {
                    assertNotEquals(0, planes);
                    skipped++;
                }
            }
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < i; j++) {
                    if (rank[i] < rank[j]) {
                        assertTrue(high[i] + 1.0 / (1 << 24) < low[j]);
                        moved++;
                    }
                }
            }
        }
        assertTrue(skipped > 0 && moved > 0);
    }
}
