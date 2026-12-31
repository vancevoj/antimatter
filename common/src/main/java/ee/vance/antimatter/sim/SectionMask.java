package ee.vance.antimatter.sim;

import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.core.BlockPos;

/**
 * Two questions per layer (16x16 blocks) of a section, kept in one int: does any block there reach out of its own cell
 * (bits 0 to 15: fences, walls, blocks with a shape that depends on more than the state, moving pistons), and does any
 * block there do something to an entity inside it (bits 16 to 31: webs, plates, fluids, portals, climbable blocks).
 * Entity movement asks for both around every entity every tick, and nearly always the answer is no.
 * A section counts its layers when an entity first asks. Later writes only ever add bits, so a no is always true.
 */
public final class SectionMask {
    /** What the patch adds to a section. */
    public interface Holder {
        int am$mask();
    }

    static final int REACHES = 1, REACTS = 1 << 16;
    /** Moves when tags change (a tag decides which blocks end a fall): everything counted before is asked again. */
    public static volatile int epoch = 1;
    public static long scans, clear;

    private static final ClassValue<Boolean> ENTITY_INSIDE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                for (Class<?> c = type; c != null && c != BlockBehaviour.class; c = c.getSuperclass()) {
                    for (var m : c.getDeclaredMethods()) {
                        Class<?>[] p = m.getParameterTypes();
                        if (p.length == 6 && p[0] == BlockState.class && p[1] == Level.class && p[2] == BlockPos.class && p[3] == Entity.class && p[4] == InsideBlockEffectApplier.class) return true;
                    }
                }
                return false;
            } catch (Throwable t) {
                return true;
            }
        }
    };

    private SectionMask() {
    }

    /** What one block adds to its layer: REACHES, REACTS, both or nothing. */
    public static int bits(BlockState state) {
        if (state.isAir()) return 0;
        Block block = state.getBlock();
        int b = state.hasLargeCollisionShape() || block == Blocks.MOVING_PISTON ? REACHES : 0;
        return !state.getFluidState().isEmpty() || ENTITY_INSIDE.get(block.getClass()) || state.is(BlockTags.FALL_DAMAGE_RESETTING) ? b | REACTS : b;
    }

    /** Counts a section: the palette first, the 4096 blocks only when something in it matters. */
    public static int count(LevelChunkSection section) {
        scans++;
        if (section.hasOnlyAir()) return 0;
        int[] any = new int[1];
        boolean unknown = section.maybeHas(state -> {
            any[0] |= bits(state);
            return false;
        });
        if (!unknown && any[0] == 0) {
            clear++;
            return 0;
        }
        int mask = 0;
        BlockState last = null;
        int bits = 0;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state = section.getBlockState(x, y, z);
                    if (state != last) {
                        last = state;
                        bits = bits(state);
                    }
                    mask |= bits << y;
                }
            }
        }
        return mask;
    }

    public static String stats() {
        return "sections counted " + scans + ", without anything that reaches out or reacts " + clear;
    }
}
