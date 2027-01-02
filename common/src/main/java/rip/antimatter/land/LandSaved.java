package rip.antimatter.land;

import com.mojang.serialization.Codec;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** A chunk as it lies on the disk of an own world: its blocks, biomes and light, for looking at it from far away. It is never part of the game. */
final class LandSaved {
    private static final Codec<PalettedContainer<BlockState>> BLOCKS = PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY, BlockState.CODEC, PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());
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
        if (!tag.getString("Status").endsWith("full") || tag.getInt("DataVersion") != net.minecraft.SharedConstants.getCurrentVersion().getDataVersion().getVersion()) return null;
        Registry<Biome> names = level.registryAccess().registryOrThrow(Registries.BIOME);
        Codec<PalettedContainerRO<Holder<Biome>>> looks = PalettedContainer.codecRO(names.asHolderIdMap(), names.holderByNameCodec(), PalettedContainer.Strategy.SECTION_BIOMES, names.getHolderOrThrow(Biomes.PLAINS));
        LandSaved s = new LandSaved(level.getSectionsCount(), level.getMinBuildHeight(), tag.getBoolean("isLightOn"));
        ListTag sections = tag.getList("sections", 10);
        for (int i = 0; i < sections.size(); i++) {
            CompoundTag t = sections.getCompound(i);
            int at = t.getByte("Y") - (s.low >> 4);
            if (at < 0 || at >= s.blocks.length) continue;
            if (t.contains("block_states", 10)) {
                PalettedContainer<BlockState> b = BLOCKS.parse(NbtOps.INSTANCE, t.getCompound("block_states")).resultOrPartial(e -> {
                }).orElse(null);
                if (b != null && b.maybeHas(v -> !v.isAir())) s.blocks[at] = b;
            }
            if (t.contains("biomes", 10)) s.biomes[at] = looks.parse(NbtOps.INSTANCE, t.getCompound("biomes")).resultOrPartial(e -> {
            }).orElse(null);
            if (t.contains("SkyLight", 7)) s.sky[at] = new DataLayer(t.getByteArray("SkyLight"));
            if (t.contains("BlockLight", 7)) s.lamps[at] = new DataLayer(t.getByteArray("BlockLight"));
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
