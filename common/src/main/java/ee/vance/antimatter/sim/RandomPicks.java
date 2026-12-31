package ee.vance.antimatter.sim;

import ee.vance.antimatter.chunks.PaletteReads;
import net.minecraft.core.BlockPos;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;

/**
 * A random tick picks a block, and nearly always it is one that does nothing. A section remembers which entries of its
 * palette tick at random (blocks or their fluids), so such a pick ends at the packed number, before the palette, the
 * block and its fluid are read from memory that is cold every time. The place a natural spawn starts from is such a pick
 * too: most of them hit solid ground, where nothing spawns.
 */
public final class RandomPicks {
    /** What the patch adds to a section: the entries that tick, as bits, counted again after any write. */
    public interface Holder {
        long am$ticking(PalettedContainer.Data<BlockState> data);

        /** The entries that are redstone conductors wherever they stand. */
        long am$solid(PalettedContainer.Data<BlockState> data);
    }

    private RandomPicks() {
    }

    /** The block at this place of the section, or null when it is one that does not tick at random. */
    static BlockState at(LevelChunkSection section, int x, int y, int z) {
        PalettedContainer.Data<BlockState> data = section.getStates().data;
        if (section instanceof Holder holder && data.storage() instanceof SimpleBitStorage bits && bits.getClass() == SimpleBitStorage.class && bits.getBits() <= 6) {
            int id = PaletteReads.id(bits, y << 8 | z << 4 | x);
            return (holder.am$ticking(data) >>> id & 1L) == 0L ? null : data.palette().valueFor(id);
        }
        return section.getBlockState(x, y, z);
    }

    /** The block here conducts redstone (a natural spawn never starts in it). False also when that takes a closer look. */
    public static boolean solid(ChunkAccess chunk, BlockPos pos) {
        if (chunk.getClass() != LevelChunk.class) return false;
        int i = chunk.getSectionIndex(pos.getY());
        LevelChunkSection[] sections = chunk.getSections();
        if (i < 0 || i >= sections.length || !(sections[i] instanceof Holder holder) || sections[i].hasOnlyAir()) return false;
        PalettedContainer.Data<BlockState> data = sections[i].getStates().data;
        return data.storage() instanceof SimpleBitStorage bits && bits.getClass() == SimpleBitStorage.class && bits.getBits() <= 6
                && (holder.am$solid(data) >>> PaletteReads.id(bits, (pos.getY() & 15) << 8 | (pos.getZ() & 15) << 4 | pos.getX() & 15) & 1L) != 0L;
    }

    public static long countSolid(Palette<BlockState> palette) {
        long bits = 0;
        for (int i = 0, n = Math.min(64, palette.getSize()); i < n; i++) {
            BlockState state = palette.valueFor(i);
            // a block of a mod, or one whose shape depends on the place, is asked where it stands
            if (state.getBlock().getClass().getName().startsWith("net.minecraft.") && !state.getBlock().hasDynamicShape() && state.isRedstoneConductor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) bits |= 1L << i;
        }
        return bits;
    }

    public static long count(Palette<BlockState> palette) {
        long bits = 0;
        for (int i = 0, n = Math.min(64, palette.getSize()); i < n; i++) {
            BlockState state = palette.valueFor(i);
            if (state.isRandomlyTicking() || state.getFluidState().isRandomlyTicking()) bits |= 1L << i;
        }
        return bits;
    }
}
