package ee.vance.antimatter.worldgen.surface;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.material.FluidState;

/**
 * Writes stretches of one block into the sections of a new chunk. A section that is still all air takes them straight into
 * its packed words and counts once per stretch; the palette grows through the game's own code, so it holds the same blocks
 * in the same order. Any other section is written block by block as the game does it.
 */
final class Sections {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private final LevelChunkSection[] sections;
    private final boolean[] fresh;
    private final int minY;

    Sections(ChunkAccess chunk) {
        sections = chunk.getSections();
        minY = chunk.getMinY();
        fresh = new boolean[sections.length];
        for (int i = 0; i < fresh.length; i++) {
            PalettedContainer<BlockState> states = sections[i].getStates();
            fresh[i] = sections[i].hasOnlyAir() && states.bitsPerEntry() == 0 && states.get(0, 0, 0) == AIR;
        }
    }

    /** From height {@code from} up to {@code to}, both included, every block of the column once at most. */
    void write(int x, int z, int from, int to, BlockState state) {
        while (to >= from) {
            int i = to - minY >> 4, low = Math.max(from, minY + (i << 4)), n = to - low + 1;
            LevelChunkSection section = sections[i];
            if (!fresh[i]) for (int y = to; y >= low; y--) section.setBlockState(x, y & 15, z, state, false);
            else if (state != AIR) {
                PalettedContainer<BlockState> states = section.states;
                int id = states.data.palette().idFor(state, states); // may replace the data
                var storage = states.data.storage();
                int bits = storage.getBits(), y0 = low & 15;
                if (bits == 4) {
                    long[] words = storage.getRaw();
                    long v = (long) id << (x << 2);
                    for (int at = y0 << 4 | z, last = at + (n - 1 << 4); at <= last; at += 16) words[at] |= v;
                } else if (bits != 0) for (int k = 0; k < n; k++) storage.set(y0 + k << 8 | z << 4 | x, id);
                if (!state.isAir()) {
                    section.nonEmptyBlockCount += (short) n;
                    if (state.isRandomlyTicking()) section.tickingBlockCount += (short) n;
                    FluidState fluid = state.getFluidState();
                    if (!fluid.isEmpty()) {
                        section.fluidCount += (short) n;
                        if (fluid.isRandomlyTicking()) section.tickingFluidCount += (short) n;
                    }
                }
            }
            to = low - 1;
        }
    }
}
