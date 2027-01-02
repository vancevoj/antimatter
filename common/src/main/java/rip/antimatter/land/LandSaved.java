package rip.antimatter.land;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** A chunk as it lies on the disk of an own world: its blocks, biomes and light, for looking at it from far away. It is never part of the game. (Minecraft 26.3) */
final class LandSaved {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    /** By section from the lowest. Null: nothing but air, and for light: not written down. */
    final PalettedContainer<BlockState>[] blocks;
    final PalettedContainerRO<Holder<Biome>>[] biomes;
    private final DataLayer[] sky, lamps;
    /** The lowest block. */
    final int low;
    private final boolean lit;
    static final int UNKNOWN = Integer.MIN_VALUE;
    /** {@link LandClose} finds it out. */
    volatile int deep = UNKNOWN;

    @SuppressWarnings("unchecked")
    private LandSaved(int sections, int low, boolean lit) {
        blocks = new PalettedContainer[sections];
        biomes = new PalettedContainerRO[sections];
        sky = new DataLayer[sections];
        lamps = new DataLayer[sections];
        this.low = low;
        this.lit = lit;
    }

    /** One that is being read. The game's thread for its files only fetches it, a worker makes blocks of it. */
    static final class Coming {
        private final ServerLevel level;
        private CompletableFuture<Optional<CompoundTag>> file;
        private LandSaved made;

        Coming(ServerLevel level, int x, int z) {
            this.level = level;
            file = level.getChunkSource().chunkMap.read(new ChunkPos(x, z));
        }

        synchronized boolean here() {
            return file == null || file.isDone();
        }

        /** Null: nobody was there, or it was left unfinished, or by another version of the game. Only when it is {@link #here}. */
        synchronized LandSaved get() {
            if (file == null) return made;
            try {
                made = file.join().map(tag -> read(level, tag)).orElse(null);
            } catch (RuntimeException broken) {
                made = null; // the land stays there, and the game itself says what is wrong when somebody goes there
            }
            file = null;
            return made;
        }
    }

    private static LandSaved read(ServerLevel level, CompoundTag tag) {
        if (!tag.getStringOr("Status", "").endsWith("full") || tag.getIntOr("DataVersion", 0) != SharedConstants.getCurrentVersion().dataVersion().version()) return null;
        var kinds = level.palettedContainerFactory();
        LandSaved s = new LandSaved(level.getSectionsCount(), level.getMinY(), tag.getBooleanOr("isLightOn", false));
        ListTag sections = tag.getListOrEmpty("sections");
        for (int i = 0; i < sections.size(); i++) {
            CompoundTag t = sections.getCompoundOrEmpty(i);
            int at = t.getByteOr("Y", (byte) 0) - (s.low >> 4);
            if (at < 0 || at >= s.blocks.length) continue;
            PalettedContainer<BlockState> b = t.getCompound("block_states").flatMap(c -> kinds.blockStatesContainerCodec().parse(NbtOps.INSTANCE, c).resultOrPartial(e -> {
            })).orElse(null);
            if (b != null && b.maybeHas(v -> !v.isAir())) s.blocks[at] = b;
            s.biomes[at] = t.getCompound("biomes").flatMap(c -> kinds.biomeContainerCodec().parse(NbtOps.INSTANCE, c).resultOrPartial(e -> {
            })).orElse(null);
            s.sky[at] = t.getByteArray("SkyLight").map(DataLayer::new).orElse(null);
            s.lamps[at] = t.getByteArray("BlockLight").map(DataLayer::new).orElse(null);
        }
        return s;
    }

    BlockState block(int x, int y, int z) {
        int s = y - low >> 4;
        return s < 0 || s >= blocks.length || blocks[s] == null ? AIR : blocks[s].get(x & 15, y & 15, z & 15);
    }

    Holder<Biome> biome(int x, int y, int z) {
        int s = Math.max(0, Math.min(biomes.length - 1, y - low >> 4));
        return biomes[s] == null ? null : biomes[s].get((x & 15) >> 2, (y & 15) >> 2, (z & 15) >> 2);
    }

    int lamp(int x, int y, int z) {
        int s = y - low >> 4;
        return s < 0 || s >= lamps.length || lamps[s] == null ? 0 : lamps[s].get(x & 15, y & 15, z & 15);
    }

    /** What is not written down has the light of the lowest blocks above that are. */
    int sky(int x, int y, int z) {
        int s = y - low >> 4;
        if (!lit || s >= sky.length) return 15;
        if (s < 0) return 0;
        if (sky[s] != null) return sky[s].get(x & 15, y & 15, z & 15);
        while (++s < sky.length) if (sky[s] != null) return sky[s].get(x & 15, 0, z & 15);
        return 15;
    }
}
