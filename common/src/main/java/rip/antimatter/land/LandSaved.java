package rip.antimatter.land;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.chunk.storage.RegionFileCache;

import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;

/** A chunk as it lies on the disk of an own world: its blocks, biomes and light, for looking at it from far away. It is never part of the game. */
final class LandSaved {
    /** By section from the lowest, in the order of the file. A block is its number times 16 and its data. Null: nothing but air, and for light: not written down. */
    final char[][] blocks = new char[16][];
    private final byte[][] sky = new byte[16][], lamps = new byte[16][];
    private final byte[] biomes;
    /** Light of the sky where nothing is written down. */
    private final int open;
    static final int UNKNOWN = Integer.MIN_VALUE;
    /** {@link LandClose} finds it out. */
    volatile int deep = UNKNOWN;

    private LandSaved(byte[] biomes, int open) {
        this.biomes = biomes;
        this.open = open;
    }

    /** Null: nobody was there, or it was left unfinished. Any worker: the game itself guards its files. */
    static LandSaved read(File world, int x, int z, boolean daylight) {
        // Asking the game for a file that is not there would make an empty one.
        if (!new File(new File(world, "region"), "r." + (x >> 5) + "." + (z >> 5) + ".mca").exists()) return null;
        NBTTagCompound level;
        try (DataInputStream in = RegionFileCache.getChunkInputStream(world, x, z)) {
            if (in == null) return null;
            level = CompressedStreamTools.read(in).getCompoundTag("Level");
        } catch (IOException | RuntimeException broken) {
            return null; // the land stays there, and the game itself says what is wrong when somebody goes there
        }
        if (!level.getBoolean("TerrainPopulated")) return null;
        byte[] biomes = level.getByteArray("Biomes");
        LandSaved s = new LandSaved(biomes.length == 256 ? biomes : null, daylight ? 15 : 0);
        NBTTagList sections = level.getTagList("Sections", 10);
        for (int i = 0; i < sections.tagCount(); i++) {
            NBTTagCompound t = sections.getCompoundTagAt(i);
            int at = t.getByte("Y");
            byte[] ids = t.getByteArray("Blocks"), data = t.getByteArray("Data"), more = t.getByteArray("Add");
            if (at < 0 || at > 15 || ids.length != 4096 || data.length != 2048) continue;
            char[] to = new char[4096];
            boolean any = false;
            for (int k = 0; k < 4096; k++) {
                int id = ids[k] & 255 | (more.length == 2048 ? half(more, k) << 8 : 0);
                if (id == 0) continue;
                to[k] = (char) (id << 4 | half(data, k));
                any = true;
            }
            if (any) s.blocks[at] = to;
            byte[] light = t.getByteArray("SkyLight"), lamp = t.getByteArray("BlockLight");
            if (light.length == 2048) s.sky[at] = light;
            if (lamp.length == 2048) s.lamps[at] = lamp;
        }
        return s;
    }

    private static int half(byte[] of, int i) {
        return of[i >> 1] >> ((i & 1) << 2) & 15;
    }

    private static int place(int x, int y, int z) {
        return (y & 15) << 8 | (z & 15) << 4 | x & 15;
    }

    char block(int x, int y, int z) {
        char[] s = y < 0 || y > 255 ? null : blocks[y >> 4];
        return s == null ? 0 : s[place(x, y, z)];
    }

    /** Its number, or -1. */
    int biome(int x, int z) {
        return biomes == null ? -1 : biomes[(z & 15) << 4 | x & 15] & 255;
    }

    int lamp(int x, int y, int z) {
        byte[] s = y < 0 || y > 255 ? null : lamps[y >> 4];
        return s == null ? 0 : half(s, place(x, y, z));
    }

    /** What is not written down has the light of the lowest blocks above that are. */
    int sky(int x, int y, int z) {
        if (y > 255) return open;
        if (y < 0) return 0;
        int s = y >> 4;
        if (sky[s] != null) return half(sky[s], place(x, y, z));
        while (++s < 16) if (sky[s] != null) return half(sky[s], place(x, 0, z));
        return open;
    }
}
