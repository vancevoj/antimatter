package ee.vance.antimatter.fx;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.function.Predicate;

/** Outer cells of the collision cursor lie on a face (1), edge (2), or corner (3). Corners never participate. */
final class ParticleShell implements Predicate<BlockState> {
    static final int NO_LARGE = 1;
    static final int NO_PISTON = 2;

    // A render-thread scratch predicate. A moving piston, a global palette or an exhausted search budget
    // all give zero (full scan). On packs that need a fresh proof per motion, limit the cost of a miss.
    private static final int MAX_FRESH_STATES = 48;
    private int left;
    private boolean large;

    int flags(LevelChunkSection section, boolean reusable) {
        left = reusable ? Integer.MAX_VALUE : MAX_FRESH_STATES;
        large = false;
        return section.maybeHas(this) ? 0 : large ? NO_PISTON : NO_PISTON | NO_LARGE;
    }

    @Override
    public boolean test(BlockState state) {
        if (left-- == 0 || state.is(Blocks.MOVING_PISTON)) {
            return true;
        }
        large |= state.hasLargeCollisionShape();
        return false;
    }

    /** True if one palette covers the entire padded box, including at negative section boundaries. */
    static boolean oneSection(int x0, int x1, int y0, int y1, int z0, int z1) {
        return ((x0 ^ x1) | (y0 ^ y1) | (z0 ^ z1)) >>> 4 == 0;
    }

    /** A moving piston can matter on an edge. Only a large collision shape can matter on a face. */
    static int depth(int flags) {
        return (flags & NO_PISTON) == 0 ? 2 : (flags & NO_LARGE) == 0 ? 1 : 0;
    }

    /** Once the outer axes use up the allowance, omit both ends of all remaining axes. */
    static int inset(int used, int depth) {
        return used >= depth ? 1 : 0;
    }

    /** Number of non-corner cells omitted, given the side lengths of the padded box. */
    static int omitted(int width, int height, int length, int depth) {
        return switch (depth) {
            case 0 -> width * height * length - 8 - (width - 2) * (height - 2) * (length - 2);
            case 1 -> 4 * (width + height + length - 6);
            default -> 0;
        };
    }
}
