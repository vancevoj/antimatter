package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.QuadInstance;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.platform.Seam;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;
import java.util.Locale;

/**
 * Blocks on their way ({@code render.movingBlocks}): what a piston pushes, falling sand and gravel. In every frame the game
 * works out the corner shadows of each of them anew, some fifty questions for light per face. But they only depend on the
 * block, its place, the biome and the light of the 27 blocks around it (everything next to a moving block counts as air), and
 * between two ticks none of that changes. So the finished faces are kept with those 27 values, and as long as they are the
 * same the faces are handed on as they were. Now and then one is made the game's way and compared. Render thread.
 */
public final class MovingBlocks {
    private static final int CHECKS = 48;

    private static final class Kept implements BlockQuadOutput {
        BlockState state;
        BlockStateModel model;
        Object biome, sides;
        long seed;
        boolean corners;
        final int[] around = new int[27];
        int n;
        BakedQuad[] quads = new BakedQuad[8];
        /** Per face: place, colour, overlay, then light and brightness of its corners. */
        int[] numbers = new int[8 * SIZE];
        BlockQuadOutput next;

        @Override
        public void put(float x, float y, float z, BakedQuad quad, QuadInstance q) {
            if (n == quads.length) {
                quads = Arrays.copyOf(quads, n * 2);
                numbers = Arrays.copyOf(numbers, n * 2 * SIZE);
            }
            int at = n * SIZE;
            quads[n++] = quad;
            numbers[at] = Float.floatToRawIntBits(x);
            numbers[at + 1] = Float.floatToRawIntBits(y);
            numbers[at + 2] = Float.floatToRawIntBits(z);
            numbers[at + 3] = q.getColor();
            numbers[at + 4] = q.overlayCoords();
            for (int i = 0; i < 4; i++) {
                numbers[at + 5 + i] = q.getLightCoords(i);
                numbers[at + 9 + i] = q.getBrightness(i);
            }
            if (next != null) next.put(x, y, z, quad, q); // last: it may change the colour
        }

        void play(BlockQuadOutput out) {
            for (int f = 0, p = 0; f < n; f++, p += SIZE) {
                face.setColor(numbers[p + 3]);
                face.setOverlayCoords(numbers[p + 4]);
                for (int i = 0; i < 4; i++) {
                    face.setLightCoords(i, numbers[p + 5 + i]);
                    face.setBrightness(i, (short) numbers[p + 9 + i]);
                }
                out.put(Float.intBitsToFloat(numbers[p]), Float.intBitsToFloat(numbers[p + 1]), Float.intBitsToFloat(numbers[p + 2]), quads[f], face);
            }
        }

        boolean same(Kept o) {
            if (n != o.n) return false;
            for (int i = 0; i < n; i++) if (quads[i] != o.quads[i]) return false;
            return Arrays.equals(numbers, 0, n * SIZE, o.numbers, 0, n * SIZE);
        }
    }

    private static final int SIZE = 13;
    private static Long2ObjectOpenHashMap<Kept> now = new Long2ObjectOpenHashMap<>(), before = new Long2ObjectOpenHashMap<>();
    private static long turned;
    private static final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    private static final int[] light = new int[27];
    private static final QuadInstance face = new QuadInstance();
    private static long asked, made, checked;

    private MovingBlocks() {
    }

    /** The game's way of making the faces of one block. */
    public interface Game {
        void make(BlockQuadOutput out);
    }

    /** One moving block, from what is kept or made now. */
    public static void draw(MovingBlockRenderState level, BlockPos pos, BlockState state, BlockStateModel model, long seed, boolean corners, BlockQuadOutput out, Game game) {
        if (!Feature.MOVING_BLOCKS.on()) {
            game.make(out);
            return;
        }
        long time = System.nanoTime();
        if (time - turned > 250_000_000L) { // what nobody asked for during a quarter of a second goes
            Long2ObjectOpenHashMap<Kept> old = before;
            before = now;
            now = old;
            now.clear();
            turned = time;
        }
        asked++;
        look(level, pos);
        long key = pos.asLong();
        Kept k = now.get(key);
        if (k == null && (k = before.remove(key)) != null) now.put(key, k);
        if (k != null && k.state == state && k.model == model && k.seed == seed && k.corners == corners && k.biome == level.biome && k.sides == level.cardinalLighting && Arrays.equals(k.around, light)) {
            if (checked < CHECKS || (asked & 4095) == 0) {
                checked++;
                Kept fresh = new Kept();
                game.make(fresh);
                if (!fresh.same(k)) {
                    look(level, pos);
                    if (!Arrays.equals(k.around, light)) { // the light worker was faster: both are right, for their moment
                        now.remove(key);
                        fresh.play(out);
                        return;
                    }
                    Guard.disable(Feature.MOVING_BLOCKS, "a block came out differently: " + state);
                    game.make(out);
                    return;
                }
            }
            k.play(out);
            return;
        }
        if (!Seam.plainModel(model)) {
            game.make(out);
            return;
        }
        made++;
        if (k == null) now.put(key, k = new Kept());
        k.state = state;
        k.model = model;
        k.seed = seed;
        k.corners = corners;
        k.biome = level.biome;
        k.sides = level.cardinalLighting;
        System.arraycopy(light, 0, k.around, 0, 27);
        k.n = 0;
        k.next = out;
        try {
            game.make(k);
        } catch (Throwable t) {
            now.remove(key);
            throw t;
        } finally {
            k.next = null;
        }
        look(level, pos);
        if (!Arrays.equals(k.around, light)) now.remove(key); // the light changed while the faces were made
    }

    /** The light of the 27 blocks around it: the only thing of the world that goes into the faces. */
    private static void look(MovingBlockRenderState level, BlockPos pos) {
        var block = level.getLightEngine().getLayerListener(LightLayer.BLOCK);
        var sky = level.getLightEngine().getLayerListener(LightLayer.SKY);
        int i = 0;
        for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            at.set(pos.getX() + x, pos.getY() + y, pos.getZ() + z);
            light[i++] = block.getLightValue(at) << 8 | sky.getLightValue(at);
        }
    }

    /** Another world, or other models. */
    public static void forget() {
        now.clear();
        before.clear();
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Moving blocks: %s, %d drawn, %.0f%% from kept faces, %d compared", Feature.MOVING_BLOCKS.on() ? "on" : "off", asked, 100.0 * (asked - made) / Math.max(1, asked), checked);
    }
}
