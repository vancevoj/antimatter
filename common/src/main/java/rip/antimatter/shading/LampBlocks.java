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
        if (b == Blocks.lava || b == Blocks.flowing_lava || b == Blocks.fire) return 1;
        if (b == Blocks.beacon) return 2;
        if (b == Blocks.sea_lantern) return 3;
        if (b == Blocks.redstone_torch || b == Blocks.lit_redstone_ore) return 4;
        if (b == Blocks.portal || b == Blocks.end_portal) return 5;
        if (b == Blocks.glowstone || b == Blocks.lit_redstone_lamp || b == Blocks.lit_pumpkin) return 6;
        return 0;
    }

    short[] read(Object source, int x, int y, int z) {
        if (!(source instanceof World) || y < 0 || y >= 16) return null;
        Chunk chunk = ((World) source).getChunkProvider().provideChunk(x, z);
        if (chunk == null) return null;
        ExtendedBlockStorage storage = chunk.getBlockStorageArray()[y];
        if (storage == null || storage.isEmpty()) return null;
        Snapshots.Version version = storage instanceof Snapshots.Version ? (Snapshots.Version) storage : null;
        int before = version == null ? 0 : version.am$version();
        Entry last = known.get(storage);
        if (last != null && version != null && last.revision == before) return last.cells;
        Entry copy = new Entry(before);
        for (int i = 0; i < 4096; i++) {
            IBlockState state = storage.get(i & 15, i >> 8, i >> 4 & 15);
            if (state.getBlock() == Blocks.air) continue;
            int gives = Math.max(0, Math.min(15, state.getBlock().getLightValue()));
            int takes = Math.max(0, Math.min(15, state.getBlock().getLightOpacity()));
            int group = gives == 0 ? 0 : group(state.getBlock());
            copy.cells[i] = (short) (takes | gives << 4 | group << 8);
            if (group != 0) copy.cells[4096] = 1;
        }
        if (version != null && version.am$version() == before) known.put(storage, copy);
        return copy.cells;
    }
}
