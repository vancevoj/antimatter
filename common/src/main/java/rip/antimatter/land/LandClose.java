package rip.antimatter.land;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Four saved chunks with all of their blocks, as the game would draw them: the models, pictures and light it has for them ({@link LandModels}), seen from far away. Any worker.
 *
 * <p>A corner is 24 bytes: the sixteen of {@link LandVertices}, with {@link #REAL} for the picture, then how far it is into its block (256ths, and 1 when a place is below 0), then the
 * place in the picture of all blocks.
 */
final class LandClose {
    static final int BYTES = 24, REAL = 63;
    /** More corners than anybody draws at once. */
    private static final int MOST = 1 << 18;

    /** @param moving the pictures in it that move: water, lava, fire */
    record Made(long key, ByteBuffer solid, int solids, ByteBuffer clear, int clears, Object[] moving) {
        void free() {
            MemoryUtil.memFree(solid);
            MemoryUtil.memFree(clear);
        }

        long bytes() {
            return (long) (solids + clears) * BYTES;
        }
    }

    private final LandSaved[] chunks;
    private final int x0, z0, deepest;
    final int low, high;
    private final boolean skyLow, single, head;
    /** A shader pack shades the sides itself. */
    final boolean shaded;
    private final LandModels models = new LandModels(this);
    private final Map<ColorResolver, int[]> tints = new IdentityHashMap<>();
    // ---- the four corners that are being told
    private final float[] px = new float[4], py = new float[4], pz = new float[4], tu = new float[4], tv = new float[4];
    private final int[] colour = new int[4], light = new int[4];
    private float lastX = Float.NaN, lastY, lastZ;
    private int corner, baseX, baseY, baseZ, kind;
    private ByteBuffer to, solid = MemoryUtil.memAlloc(1 << 18), clear = MemoryUtil.memAlloc(1 << 14);
    private boolean water;
    /** In the middle of a picture without holes. */
    private final float blackU, blackV;

    /** @param chunks four by four of them, the piece in the middle. {@code skyLow}: see {@link LandVertices}. {@code pack}: a shader pack shades the sides itself */
    private LandClose(long key, LandSaved[] chunks, boolean skyLow, boolean pack) {
        this.chunks = chunks;
        this.skyLow = skyLow;
        shaded = !pack;
        single = pack || LandModels.SINGLE;
        head = !pack;
        x0 = LandKey.x(key) * LandKey.SIZE;
        z0 = LandKey.z(key) * LandKey.SIZE;
        low = chunks[5].low;
        high = low + chunks[5].blocks.length * 16;
        int most = low;
        for (LandSaved c : chunks) {
            if (c.deep == LandSaved.UNKNOWN) c.deep = ground(c);
            most = Math.max(most, c.deep);
        }
        deepest = most;
        var stone = LandModels.picture(Blocks.STONE.defaultBlockState());
        blackU = (stone.getU0() + stone.getU1()) / 2;
        blackV = (stone.getV0() + stone.getV1()) / 2;
    }

    static Made make(long key, LandSaved[] chunks, boolean skyLow, boolean pack) {
        LandClose c = new LandClose(key, chunks, skyLow, pack);
        try {
            if (c.head) { // where it lies, in the place of the first rectangle
                for (ByteBuffer b : new ByteBuffer[]{c.solid, c.clear}) {
                    for (int i = 0; i < 4 * BYTES; i += 4) b.putInt(0);
                    b.putInt(0, c.x0).putInt(4, c.z0);
                }
            }
            Object[] moving = c.models.during(c::all);
            return new Made(key, c.solid, c.solid.position() / BYTES, c.clear, c.clear.position() / BYTES, moving);
        } catch (Throwable t) {
            MemoryUtil.memFree(c.solid);
            MemoryUtil.memFree(c.clear);
            throw t;
        }
    }

    private void all() {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int c = 0; c < 4; c++) {
            LandSaved chunk = chunks[(c >> 1) * 4 + 5 + (c & 1)];
            int cx = x0 + (c & 1) * 16, cz = z0 + (c >> 1) * 16;
            for (int s = 0; s < chunk.blocks.length; s++) {
                if (chunk.blocks[s] == null) continue;
                int from = low + s * 16;
                baseX = cx - x0;
                baseY = from + 2048;
                baseZ = cz - z0;
                for (int i = 0; i < 4096; i++) {
                    int ix = i & 15, iy = i >> 8, iz = i >> 4 & 15, x = cx + ix, y = from + iy, z = cz + iz;
                    BlockState state = chunk.blocks[s].get(ix, iy, iz);
                    if (y <= deepest && !full(state) && open(x, y, z)) dark(x, y, z, ix, iy, iz);
                    if (state.isAir() || y <= deepest && !seen(x, y, z)) continue;
                    at.set(x, y, z);
                    FluidState fluid = state.getFluidState();
                    if (!fluid.isEmpty()) {
                        water = fluid.is(FluidTags.WATER);
                        kind = water ? LandKind.WATER : LandKind.ILLUMINATED;
                        lastX = Float.NaN;
                        models.fluid(at, state, fluid);
                        water = false;
                    }
                    if (state.getRenderShape() != RenderShape.MODEL) continue;
                    kind = kind(state);
                    models.block(at, ix, iy, iz, state);
                }
            }
        }
    }

    /** The next faces are ones light goes through. A pack has only its water for that: with one, glass and ice stay as they are. */
    void through(boolean yes) {
        to = water && yes || yes && shaded ? clear : solid;
    }

    /** A roof thinner than this over more air than that is no ground: a bridge, a platform or an island in the air. Whoever looks sees what is below it. */
    private static final int ROOF = 12, ROOM = 6;

    /** The lowest surface of a chunk. Below it only what light of the sky or water reaches is looked at, and no cave. */
    private static int ground(LandSaved c) {
        int least = c.low + c.blocks.length * 16;
        for (int z = 0; z < 16; z += 3) {
            for (int x = 0; x < 16; x += 3) {
                int s = c.blocks.length - 1;
                while (s > 0 && c.blocks[s] == null) s--;
                int y = c.low + s * 16 + 15;
                y = down(c, x, y, z, false);
                while (y > c.low) {
                    int under = down(c, x, y, z, true);
                    if (y - under >= ROOF || under == c.low) break;
                    int next = down(c, x, under, z, false);
                    if (under - next < ROOM) break;
                    y = next;
                }
                least = Math.min(least, y);
            }
        }
        return least - 1;
    }

    /** The next place from here down where something stands, or does not. */
    private static int down(LandSaved c, int x, int y, int z, boolean stands) {
        while (y > c.low && LandModels.stands(c.block(x, y, z)) == stands) y--;
        return y;
    }

    /** Nothing behind it is seen. Not so with slabs, stairs, fences, paths and farmland. */
    private static boolean full(BlockState s) {
        return s.canOcclude() && LandModels.cube(s);
    }

    /** Whoever looks from outside may see into this place. */
    private boolean open(int x, int y, int z) {
        LandSaved c = chunk(x, z);
        BlockState s = c.block(x, y, z);
        return !full(s) && (y >= c.deep || c.sky(x, y, z) > 0 || !s.getFluidState().isEmpty());
    }

    private boolean seen(int x, int y, int z) {
        for (Direction d : Direction.values()) if (open(x + d.getStepX(), y + d.getStepY(), z + d.getStepZ())) return true;
        return false;
    }

    /** Where the last light of a cave's mouth ends nothing more is looked at. Whoever looks in sees the dark there, and not the sky behind the land. */
    private void dark(int x, int y, int z, int ix, int iy, int iz) {
        for (Direction d : Direction.values()) {
            int bx = x + d.getStepX(), by = y + d.getStepY(), bz = z + d.getStepZ();
            if (full(chunk(bx, bz).block(bx, by, bz)) || open(bx, by, bz)) continue;
            kind = LandKind.STONE;
            through(false);
            // A wall on that side of this block that looks back at it.
            float ax = d.getStepX() > 0 ? 1 : 0, ay = d.getStepY() > 0 ? 1 : 0, az = d.getStepZ() > 0 ? 1 : 0;
            boolean turned = d.getStepX() + d.getStepY() + d.getStepZ() > 0;
            for (int i = 0; i < 4; i++) {
                int k = turned ? 3 - i : i, u = k == 1 || k == 2 ? 1 : 0, v = k >> 1;
                float qx = d.getAxis() == Direction.Axis.X ? ax : u, qy = d.getAxis() == Direction.Axis.Y ? ay : d.getAxis() == Direction.Axis.X ? u : v, qz = d.getAxis() == Direction.Axis.Z ? az : v;
                corner(ix + qx, iy + qy, iz + qz, 0xFF080606, blackU, blackV, 0);
            }
        }
    }

    private static int kind(BlockState s) {
        if (s.getLightEmission() >= 10) return LandKind.ILLUMINATED;
        if (s.is(BlockTags.LEAVES)) return LandKind.LEAVES;
        if (s.is(Blocks.GRASS_BLOCK) || !LandModels.stands(s)) return LandKind.GRASS;
        if (s.is(BlockTags.LOGS) || s.is(BlockTags.PLANKS) || s.is(BlockTags.WOODEN_STAIRS) || s.is(BlockTags.WOODEN_SLABS) || s.is(BlockTags.WOODEN_FENCES)) return LandKind.WOOD;
        if (s.is(BlockTags.SNOW)) return LandKind.SNOW;
        if (s.is(BlockTags.SAND)) return LandKind.SAND;
        if (s.is(BlockTags.DIRT)) return LandKind.DIRT;
        return s.is(BlockTags.TERRACOTTA) ? LandKind.TERRACOTTA : LandKind.STONE;
    }

    // ---- what the game asks (LandModels)

    private LandSaved chunk(int x, int z) {
        return chunks[((z - z0 >> 4) + 1) * 4 + (x - x0 >> 4) + 1];
    }

    BlockState block(BlockPos p) {
        return chunk(p.getX(), p.getZ()).block(p.getX(), p.getY(), p.getZ());
    }

    int light(boolean sky, BlockPos p) {
        LandSaved c = chunk(p.getX(), p.getZ());
        return sky ? c.sky(p.getX(), p.getY(), p.getZ()) : c.lamp(p.getX(), p.getY(), p.getZ());
    }

    /** The mean of five by five columns, as the game has it from the start. */
    int tint(BlockPos p, ColorResolver which) {
        int[] known = tints.computeIfAbsent(which, k -> new int[36 * 36]);
        int i = (p.getZ() - z0 + 2) * 36 + p.getX() - x0 + 2;
        if (i >= 0 && i < known.length && known[i] != 0) return known[i];
        int r = 0, g = 0, b = 0, n = 0;
        for (int dz = -2; dz <= 2; dz++) {
            for (int dx = -2; dx <= 2; dx++) {
                int x = p.getX() + dx, z = p.getZ() + dz;
                Holder<Biome> h = chunk(x, z).biome(x, p.getY(), z);
                if (h == null) continue;
                int c = which.getColor(h.value(), x, z);
                r += c >> 16 & 255;
                g += c >> 8 & 255;
                b += c & 255;
                n++;
            }
        }
        int c = n == 0 ? 0xFF808080 : 0xFF000000 | r / n << 16 | g / n << 8 | b / n;
        if (i >= 0 && i < known.length) known[i] = c;
        return c;
    }

    // ---- what the game tells

    /** One of the four corners of a face, in their order: its place from the corner of the section, its colour (red lowest), its place in the picture of all blocks, and light (lamps lowest). */
    void corner(float x, float y, float z, int rgba, float u, float v, int lit) {
        px[corner] = x;
        py[corner] = y;
        pz[corner] = z;
        colour[corner] = rgba;
        tu[corner] = u;
        tv[corner] = v;
        light[corner] = lit;
        if (++corner < 4) return;
        corner = 0;
        quad();
    }

    /** Writes the four corners. */
    private void quad() {
        if (water && single) {
            // The game gives every side of water an inner one in the same place. Where water has a depth, whether one sees one or both of them would be different from block to block.
            float sx = px[0] + px[1] + px[2] + px[3], sy = py[0] + py[1] + py[2] + py[3], sz = pz[0] + pz[1] + pz[2] + pz[3];
            boolean inner = Math.abs(sx - lastX) + Math.abs(sy - lastY) + Math.abs(sz - lastZ) < .001f;
            lastX = inner ? Float.NaN : sx;
            lastY = sy;
            lastZ = sz;
            if (inner) return;
        }
        if (to.position() / BYTES + 4 > MOST) return;
        if (to.remaining() < 4 * BYTES) {
            ByteBuffer larger = MemoryUtil.memRealloc(to, to.capacity() * 2);
            if (to == clear) clear = larger;
            else solid = larger;
            to = larger;
        }
        float ax = px[1] - px[0], ay = py[1] - py[0], az = pz[1] - pz[0], bx = px[2] - px[0], by = py[2] - py[0], bz = pz[2] - pz[0];
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        float h = Math.abs(nx), v = Math.abs(ny), w = Math.abs(nz);
        int side = v >= h && v >= w ? ny > 0 ? 1 : 0 : w >= h ? nz < 0 ? 2 : 3 : nx < 0 ? 4 : 5;
        for (int i = 0; i < 4; i++) {
            int x = Math.round((px[i] + baseX) * 256), y = Math.round((py[i] + baseY) * 256), z = Math.round((pz[i] + baseZ) * 256), sky = light[i] >> 4, lamp = light[i] & 15, c = colour[i];
            to.putShort((short) (x >> 8)).putShort((short) (y >> 8)).putShort((short) (z >> 8)).putShort((short) ((skyLow ? lamp << 4 | sky : sky << 4 | lamp) | REAL << 8));
            if (water && !shaded) c = c & 0xFFFFFF | 170 << 24;
            to.putInt(c).put((byte) kind).put((byte) side).putShort((short) 0);
            to.put((byte) x).put((byte) y).put((byte) z).put((byte) (x < 0 || z < 0 ? 1 : 0));
            to.putShort((short) Math.round(Math.max(0, Math.min(1, tu[i])) * 65535)).putShort((short) Math.round(Math.max(0, Math.min(1, tv[i])) * 65535));
        }
    }
}
