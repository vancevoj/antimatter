package ee.vance.antimatter.modern;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The blocks around the section that is being built, with their light, as plain arrays: 16 blocks each way and the two
 * next to them on every side, which is as far as faces and their shading look. The game finds every block through three
 * coordinate sums and a palette, and its light in a small hash map that forgets; one face asks for up to twenty of them.
 * Each is looked up once here, the game's way, and kept until the section is done.
 */
public final class Cube {
    private static final int OUT = 2, W = 16 + 2 * OUT, SIZE = W * W * W, UP = W * W, SOUTH = W;
    public static final int UNKNOWN = -1;
    private static final ThreadLocal<Cube> MINE = new ThreadLocal<>();
    private static final ThreadLocal<BlockPos.MutableBlockPos> ASK = ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);
    private static final AtomicLong sections = new AtomicLong();

    public final BlockState[] states = new BlockState[SIZE];
    public final int[] light = new int[SIZE];
    public final float[] shade = new float[SIZE];
    private int x, y, z;
    private final Thread owner = Thread.currentThread();
    private RenderSectionRegion region;
    /** The build that rests while this one, inside it, goes on. */
    private Cube outer;

    private Cube() {
        empty(); // zero would mean: known, and dark
    }

    /** The one this thread builds with now, or null. */
    public static Cube current() {
        Cube c = MINE.get();
        return c != null && c.region != null ? c : null;
    }

    /** Two compilers can work on the same region at once, so what lies in the region counts only when it is this thread's own and
     *  is building this region now: a worker never reads the scratch arrays of another one, which clears and reuses them. Asked
     *  for every block, so the thread's table is looked at only when another worker has taken the place in the region. No answer
     *  is always right too: the region then looks the block up itself. */
    public static Cube current(RenderSectionRegion region) {
        if (region == null) return null;
        Cube c = region.antimatter$cube;
        if (c == null) return null;
        if (c.owner != Thread.currentThread() && (c = MINE.get()) == null) return null;
        return c.region == region ? c : null;
    }

    public interface Build {
        SectionCompiler.Results build();
    }

    public static SectionCompiler.Results with(SectionPos at, RenderSectionRegion region, Build game) {
        if (!Feature.TERRAIN_MESHER.on()) return game.build();
        return build(at, region, game);
    }

    private static SectionCompiler.Results build(SectionPos at, RenderSectionRegion region, Build game) {
        open(at, region);
        try {
            SectionCompiler.Results r = game.build();
            sections.incrementAndGet();
            return r;
        } finally {
            close(region);
        }
    }

    /** From here to {@link #close} questions about this section on this thread are answered from the arrays. A build inside another one gets arrays of its own, the outer one rests. */
    public static void open(SectionPos at, RenderSectionRegion region) {
        Cube c = MINE.get();
        if (c == null || c.region != null) {
            Cube outer = c;
            c = new Cube();
            c.outer = outer;
            MINE.set(c);
            if (outer != null) outer.region.antimatter$cube = null;
        }
        c.x = at.minBlockX() - OUT;
        c.y = at.minBlockY() - OUT;
        c.z = at.minBlockZ() - OUT;
        c.region = region;
        region.antimatter$cube = c;
    }

    public static void close(RenderSectionRegion region) {
        Cube c = MINE.get();
        if (c == null || c.region != region) return;
        c.region = null;
        region.antimatter$cube = null;
        c.empty();
        if (c.outer == null) return;
        c.outer.region.antimatter$cube = c.outer;
        MINE.set(c.outer);
    }

    private void empty() {
        Arrays.fill(states, null);
        Arrays.fill(light, UNKNOWN);
        Arrays.fill(shade, Float.NaN);
    }

    /** Where a block is in the arrays, or below zero: too far away. */
    public int at(int bx, int by, int bz) {
        int dx = bx - x, dy = by - y, dz = bz - z;
        return Integer.compareUnsigned(dx, W) < 0 && Integer.compareUnsigned(dy, W) < 0 && Integer.compareUnsigned(dz, W) < 0 ? dy * UP + dz * SOUTH + dx : -1;
    }

    private boolean full(RenderSectionRegion region, int i, int bx, int by, int bz) {
        BlockState s = states[i];
        if (s == null) s = region.getBlockState(ASK.get().set(bx, by, bz));
        return s.isSolidRender();
    }

    /** A block with a full block on every side shows nothing, unless its model has faces that no neighbor can hide. */
    public static boolean buried(RenderSectionRegion region, int bx, int by, int bz, List<BlockStateModelPart> parts) {
        Cube c = current(region);
        if (c == null) return false;
        int i = c.at(bx, by, bz);
        if (i < 0 || !c.full(region, i + UP, bx, by + 1, bz) || !c.full(region, i - UP, bx, by - 1, bz) || !c.full(region, i + 1, bx + 1, by, bz)
                || !c.full(region, i - 1, bx - 1, by, bz) || !c.full(region, i + SOUTH, bx, by, bz + 1) || !c.full(region, i - SOUTH, bx, by, bz - 1)) return false;
        for (int k = 0, n = parts.size(); k < n; k++) if (!ee.vance.antimatter.fabric.Meshes.plain(parts.get(k)) || !parts.get(k).getQuads(null).isEmpty()) return false;
        return true;
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Section builder: %s, %d sections", Feature.TERRAIN_MESHER.on() ? "blocks and light read once" : "off", sections.get());
    }
}
