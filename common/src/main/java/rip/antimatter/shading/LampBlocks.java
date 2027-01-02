package rip.antimatter.shading;

import rip.antimatter.mesher.Snapshots;
import java.util.WeakHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/** Copy only opacity, emission and colour. Workers never see a live client chunk. */
final class LampBlocks {
    private final WeakHashMap<ExtendedBlockStorage, Entry> known = new WeakHashMap<>();

    private static final class Entry {
        final int revision;
        final short[] cells = new short[4097];
        Entry(int revision) { this.revision = revision; }
    }

    private static int group(Block b) {
        if (b == Blocks.LAVA || b == Blocks.FLOWING_LAVA || b == Blocks.MAGMA || b == Blocks.FIRE) return 1;
        if (b == Blocks.BEACON) return 2;
        if (b == Blocks.SEA_LANTERN) return 3;
        if (b == Blocks.REDSTONE_TORCH || b == Blocks.LIT_REDSTONE_ORE) return 4;
        if (b == Blocks.PORTAL || b == Blocks.END_PORTAL) return 5;
        if (b == Blocks.GLOWSTONE || b == Blocks.LIT_REDSTONE_LAMP || b == Blocks.LIT_PUMPKIN) return 6;
        if (b == Blocks.END_ROD) return 7;
        return 0;
    }

    short[] read(Object source, int x, int y, int z) {
        if (!(source instanceof World) || y < 0 || y >= 16) return null;
        Chunk chunk = ((World) source).getChunkProvider().getLoadedChunk(x, z);
        if (chunk == null) return null;
        ExtendedBlockStorage storage = chunk.getBlockStorageArray()[y];
        if (storage == null || storage.isEmpty()) return null;
        Snapshots.Version version = storage.getData() instanceof Snapshots.Version ? (Snapshots.Version) storage.getData() : null;
        int before = version == null ? 0 : version.am$version();
        Entry last = known.get(storage);
        if (last != null && version != null && last.revision == before) return last.cells;
        Entry copy = new Entry(before);
        for (int i = 0; i < 4096; i++) {
            IBlockState state = storage.get(i & 15, i >> 8, i >> 4 & 15);
            if (state.getBlock() == Blocks.AIR) continue;
            int gives = Math.max(0, Math.min(15, state.getLightValue()));
            int takes = Math.max(0, Math.min(15, state.getLightOpacity()));
            int group = gives == 0 ? 0 : group(state.getBlock());
            copy.cells[i] = (short) (takes | gives << 4 | group << 8);
            if (group != 0) copy.cells[4096] = 1;
        }
        if (version != null && version.am$version() == before) known.put(storage, copy);
        return copy.cells;
    }
}
