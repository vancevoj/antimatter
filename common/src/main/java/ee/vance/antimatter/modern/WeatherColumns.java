package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.model.BufferBuilderModelAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer.ColumnInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Rain and snow ({@code render.weatherCache}). The game asks for the height, the biome, the precipitation and the
 * light of up to 441 columns around the camera on every frame. None of it changes between two ticks while the camera
 * stays in its block, so it is asked once per tick; a frame only moves the texture. Columns outside the picture get no
 * vertices, the others are written in one go with the game's own arithmetic. The first frames of rain are compared with
 * the game's columns and vertices. Render thread.
 */
public final class WeatherColumns {
    private static final int MAX = 21 * 21, SIZE = 28, CHECKS = 40;
    private static final boolean LITTLE = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    /** Stands for a column in the game's lists, which only have to be as long as what is drawn. */
    private static final ColumnInstance ONE = new ColumnInstance(0, 0, 0, 0, 0, 0, 0);

    private static ClientLevel level;
    private static long time, readAt;
    private static int camX, camY, camZ, radius, count;
    private static final int[] X = new int[MAX], Z = new int[MAX], Y0 = new int[MAX], Y1 = new int[MAX], LIGHT = new int[MAX], MOVED = new int[MAX];
    private static final boolean[] SNOW = new boolean[MAX];
    private static final double[] U = new double[MAX], V = new double[MAX];
    private static final float[] A = new float[MAX], B = new float[MAX], HALF_X = new float[MAX], HALF_Z = new float[MAX];
    private static final int[] RAINING = new int[MAX], SNOWING = new int[MAX];
    private static int raining, snowing;
    private static float partial;

    // the precipitation of a column at the camera's height, asked again about once a second
    private static final int[] PX = new int[1024], PY = new int[1024], PZ = new int[1024];
    private static final Biome.Precipitation[] P = new Biome.Precipitation[1024];

    private static int checks;
    private static String odd = "";
    private static long frames, reads, seen, all;

    private WeatherColumns() {
    }

    /** True: the frame's columns are here, the game's lists hold their number. */
    public static boolean extract(ClientLevel in, float partialTicks, Vec3 camera, WeatherRenderState state, Consumer<WeatherRenderState> game) {
        if (!LITTLE || !Feature.WEATHER_CACHE.on()) return false;
        try {
            state.intensity = in.getRainLevel(partialTicks);
            if (state.intensity <= 0.0F) return true;
            state.radius = Minecraft.getInstance().options.weatherRadius().get();
            if (state.radius > 10) return false;
            int x = Mth.floor(camera.x), y = Mth.floor(camera.y), z = Mth.floor(camera.z);
            long now = System.nanoTime();
            if (in != level || in.getGameTime() != time || x != camX || y != camY || z != camZ || state.radius != radius || now - readAt > 50_000_000L) read(in, x, y, z, state.radius, now);
            partial = partialTicks;
            if (checks < CHECKS && !same(game)) {
                Arrays.fill(P, null);
                read(in, x, y, z, state.radius, now); // a block or a biome changed since the tick
                if (!same(game)) {
                    Guard.disable(Feature.WEATHER_CACHE, "a column of rain or snow came out different: " + odd);
                    return false;
                }
            }
            choose(camera);
            for (int i = 0; i < raining; i++) state.rainColumns.add(ONE);
            for (int i = 0; i < snowing; i++) state.snowColumns.add(ONE);
            frames++;
            seen += raining + snowing;
            all += count;
            return true;
        } catch (Throwable t) {
            state.rainColumns.clear();
            state.snowColumns.clear();
            Guard.fail(Feature.WEATHER_CACHE, t);
            return false;
        }
    }

    private static void read(ClientLevel in, int cx, int cy, int cz, int r, long now) {
        if (in != level) Arrays.fill(P, null);
        level = in;
        time = in.getGameTime();
        readAt = now;
        camX = cx;
        camY = cy;
        camZ = cz;
        radius = r;
        reads++;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        RandomSource random = RandomSource.createThreadLocalInstance();
        int n = 0;
        for (int z = cz - r; z <= cz + r; z++) {
            for (int x = cx - r; x <= cx + r; x++) {
                int ground = in.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), y0 = Math.max(cy - r, ground), y1 = Math.max(cy + r, ground);
                if (y1 == y0) continue;
                Biome.Precipitation p = precipitation(in, pos.set(x, cy, z));
                if (p == Biome.Precipitation.NONE) continue;
                random.setSeed(x * x * 3121 + x * 45238971 ^ z * z * 418711 + z * 13761);
                int light = LightCoordsUtil.getLightCoords(in, pos.set(x, Math.max(cy, ground), z));
                X[n] = x;
                Z[n] = z;
                Y0[n] = y0;
                Y1[n] = y1;
                SNOW[n] = p == Biome.Precipitation.SNOW;
                if (SNOW[n]) {
                    U[n] = random.nextDouble();
                    A[n] = (float) random.nextGaussian();
                    V[n] = random.nextDouble();
                    B[n] = (float) random.nextGaussian();
                    LIGHT[n] = LightCoordsUtil.pack((LightCoordsUtil.block(light) * 3 + 15) / 4, (LightCoordsUtil.sky(light) * 3 + 15) / 4);
                } else {
                    MOVED[n] = (int) (time & 131071L) + (x * x * 3121 + x * 45238971 + z * z * 418711 + z * 13761 & 0xFF);
                    A[n] = 3.0F + random.nextFloat();
                    LIGHT[n] = light;
                }
                float dx = x - cx, dz = z - cz, far = Mth.length(dx, dz);
                HALF_X[n] = -dz / far / 2.0F;
                HALF_Z[n] = dx / far / 2.0F;
                n++;
            }
        }
        count = n;
    }

    private static Biome.Precipitation precipitation(ClientLevel in, BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ(), i = x & 31 | (z & 31) << 5;
        if (P[i] != null && PX[i] == x && PY[i] == y && PZ[i] == z && (time + i) % 20 != 0) return P[i];
        Biome.Precipitation p = in.getPrecipitationAt(pos);
        PX[i] = x;
        PY[i] = y;
        PZ[i] = z;
        // A biome is looked up a few blocks around the column: as long as one of those chunks is missing, and where it is dry, ask again next tick.
        // (The client's level itself says yes to every chunk, only its chunk source knows.)
        var chunks = in.getChunkSource();
        P[i] = p != Biome.Precipitation.NONE && chunks.hasChunk(x - 4 >> 4, z - 4 >> 4) && chunks.hasChunk(x + 4 >> 4, z - 4 >> 4) && chunks.hasChunk(x - 4 >> 4, z + 4 >> 4) && chunks.hasChunk(x + 4 >> 4, z + 4 >> 4) ? p : null;
        return p;
    }

    /** Columns in the picture, in the game's order. */
    private static void choose(Vec3 camera) {
        Frustum f = Minecraft.getInstance().gameRenderer.mainCamera().getCullFrustum();
        if (Math.abs(f.getCamX() - camera.x) + Math.abs(f.getCamY() - camera.y) + Math.abs(f.getCamZ() - camera.z) > 64) f = null; // somebody else's view
        raining = snowing = 0;
        for (int i = 0; i < count; i++) {
            if (f != null && !f.isVisible(new AABB(X[i], Y0[i], Z[i], X[i] + 1, Y1[i], Z[i] + 1))) continue;
            if (SNOW[i]) SNOWING[snowing++] = i;
            else RAINING[raining++] = i;
        }
    }

    private static float u(int i) {
        return SNOW[i] ? (float) (U[i] + ((int) (time & 131071L) + partial) * 0.01F * A[i]) : 0.0F;
    }

    private static float v(int i) {
        if (!SNOW[i]) return -(MOVED[i] + partial) / 32.0F * A[i] % 32.0F;
        float v = (float) (V[i] + ((int) (time & 131071L) + partial) * B[i] * 0.001F);
        return -((float) (time & 511L) + partial) / 512.0F + v;
    }

    /** The game's {@code prepareInstances} for the columns it was told about. */
    public static boolean write(VertexConsumer to, List<ColumnInstance> columns, Vec3 camera, float maxAlpha, int radius, float intensity, BiConsumer<VertexConsumer, List<ColumnInstance>> game) {
        if (columns.isEmpty() || columns.getFirst() != ONE) return false;
        boolean snow = maxAlpha != 1.0F;
        int[] list = snow ? SNOWING : RAINING;
        int n = columns.size();
        BufferBuilder b = (BufferBuilder) to;
        long from = write(b, list, n, camera, maxAlpha, radius, intensity);
        if (checks < CHECKS) {
            checks++;
            List<ColumnInstance> theirs = new ArrayList<>(n);
            for (int k = 0; k < n; k++) theirs.add(column(list[k]));
            try (ByteBufferBuilder bytes = new ByteBufferBuilder(n * 4 * SIZE)) {
                BufferBuilder ref = new BufferBuilder(bytes, PrimitiveTopology.QUADS, DefaultVertexFormat.PARTICLE);
                game.accept(ref, theirs);
                try (var mesh = ref.buildOrThrow()) {
                    if (!mesh.vertexBuffer().equals(MemoryUtil.memByteBuffer(from, n * 4 * SIZE))) {
                        MemoryUtil.memCopy(MemoryUtil.memAddress(mesh.vertexBuffer()), from, (long) n * 4 * SIZE);
                        Guard.disable(Feature.WEATHER_CACHE, "rain or snow was written differently");
                    }
                }
            }
        }
        return true;
    }

    private static long write(BufferBuilder builder, int[] list, int n, Vec3 camera, float maxAlpha, int radius, float intensity) {
        BufferBuilderModelAccess b = (BufferBuilderModelAccess) builder;
        long from = b.antimatter$mBuffer().reserve(n * 4 * SIZE), p = from;
        float radiusSq = radius * radius;
        for (int k = 0; k < n; k++) {
            int i = list[k];
            float rx = (float) (X[i] + 0.5 - camera.x), rz = (float) (Z[i] + 0.5 - camera.z);
            int color = ARGB.toABGR(ARGB.white(Mth.lerp(Math.min(Mth.lengthSquared(rx, rz) / radiusSq, 1.0F), maxAlpha, 0.5F) * intensity)), light = LIGHT[i];
            float x0 = rx - HALF_X[i], x1 = rx + HALF_X[i], z0 = rz - HALF_Z[i], z1 = rz + HALF_Z[i];
            float y1 = (float) (Y1[i] - camera.y), y0 = (float) (Y0[i] - camera.y), u = u(i), v = v(i);
            float u0 = u + 0.0F, u1 = u + 1.0F, v0 = Y0[i] * 0.25F + v, v1 = Y1[i] * 0.25F + v;
            corner(p, x0, y1, z0, u0, v0, color, light);
            corner(p + SIZE, x1, y1, z1, u1, v0, color, light);
            corner(p + 2 * SIZE, x1, y0, z1, u1, v1, color, light);
            corner(p + 3 * SIZE, x0, y0, z0, u0, v1, color, light);
            p += 4 * SIZE;
        }
        b.antimatter$mSetVertices(b.antimatter$mVertices() + n * 4);
        b.antimatter$mSetVertexPointer(p - SIZE);
        return from;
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

    private static ColumnInstance column(int i) {
        return new ColumnInstance(X[i], Z[i], Y0[i], Y1[i], u(i), v(i), LIGHT[i]);
    }

    /** Every column the game would make right now, seen or not. */
    private static boolean same(Consumer<WeatherRenderState> game) {
        WeatherRenderState theirs = new WeatherRenderState();
        game.accept(theirs);
        int r = 0, s = 0;
        for (int i = 0; i < count; i++) {
            List<ColumnInstance> l = SNOW[i] ? theirs.snowColumns : theirs.rainColumns;
            int k = SNOW[i] ? s++ : r++;
            if (k >= l.size() || !l.get(k).equals(column(i))) {
                odd = column(i) + " for " + (k >= l.size() ? "none" : l.get(k));
                return false;
            }
        }
        odd = r + " and " + s + " columns for " + theirs.rainColumns.size() + " and " + theirs.snowColumns.size();
        return r == theirs.rainColumns.size() && s == theirs.snowColumns.size();
    }

    public static String stats() {
        long f = Math.max(1, frames);
        return String.format(Locale.ROOT, "Rain and snow: %s, %d frames, read %d times, %d of %d columns in the picture, %d compared with the game's", Feature.WEATHER_CACHE.on() ? "columns kept for a tick" : "off", frames, reads, seen / f, all / f, checks);
    }
}
