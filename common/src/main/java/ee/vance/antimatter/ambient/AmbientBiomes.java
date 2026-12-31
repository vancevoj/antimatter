package ee.vance.antimatter.ambient;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Ambient biome skip ({@code tick.ambientBiomes}).
 *
 * <p>Every client tick vanilla picks 1,334 random blocks around the player ({@code ClientLevel.animateTick}) and, for
 * each one that is not a full block, looks up its biome through the fuzzed biome zoom only to ask whether that biome
 * spawns ambient particles (nether biomes do; no vanilla overworld or end biome does). The lookup is a chunk lookup,
 * eight seeded distance evaluations and a palette read per block; in a flight over terrain it was about a quarter of
 * the render thread's Java samples.
 *
 * <p>Exact skip: the fuzzed lookup always returns a noise biome stored in a loaded chunk's biome palette, or the
 * client's fallback biome for unloaded chunks. Each chunk's palettes are checked when it arrives (and when its biomes
 * are replaced); while no loaded chunk and not the fallback biome has an ambient particle, the lookup cannot return
 * one, so it is skipped and the fallback holder (which has none) is handed to vanilla's own particle check. Nothing
 * else in vanilla reads that holder, and the call has no side effects (no random draws, no loading). When another
 * mod injects into {@code doAnimateTick} the skip stands aside.
 */
public final class AmbientBiomes {
    private static final LongOpenHashSet PARTICLE_CHUNKS = new LongOpenHashSet();
    private static ClientLevel level;
    private static Holder<Biome> fallback;
    private static boolean fallbackHasParticle;
    private static int checked; // 0 unknown, 1 ok, -1 off

    // stats
    public static long skipped;
    public static long looked;

    private AmbientBiomes() {
    }

    private static boolean particle(Holder<Biome> h) {
        return h != null && h.value().getAmbientParticle().isPresent();
    }

    private static void bind(ClientLevel l) {
        if (l != level) {
            level = l;
            PARTICLE_CHUNKS.clear();
            fallback = l.getUncachedNoiseBiome(0, 0, 0);
            fallbackHasParticle = particle(fallback);
        }
    }

    /** A chunk arrived or its biomes changed (render thread). */
    public static void scan(ClientLevel l, LevelChunk chunk) {
        if (chunk == null) {
            return;
        }
        try {
            bind(l);
            ChunkPos pos = chunk.getPos();
            boolean any = false;
            for (LevelChunkSection s : chunk.getSections()) {
                if (s.getBiomes().maybeHas(AmbientBiomes::particle)) {
                    any = true;
                    break;
                }
            }
            if (any) {
                PARTICLE_CHUNKS.add(pos.toLong());
            } else {
                PARTICLE_CHUNKS.remove(pos.toLong());
            }
        } catch (Throwable t) {
            Guard.fail(Feature.AMBIENT_BIOMES, t);
        }
    }

    public static void drop(ClientLevel l, ChunkPos pos) {
        if (l == level) {
            PARTICLE_CHUNKS.remove(pos.toLong());
        }
    }

    /** The holder to hand vanilla instead of the lookup, or null when the real lookup must run. */
    public static Holder<Biome> skip(ClientLevel l) {
        if (checked == 0) {
            String foreign = conflicts();
            checked = foreign == null ? 1 : -1;
            if (foreign != null) {
                Guard.disable(Feature.AMBIENT_BIOMES, "another mod reads the biome lookup in ClientLevel.doAnimateTick (" + foreign + ")");
            }
        }
        if (checked < 0 || l != level || fallbackHasParticle || !PARTICLE_CHUNKS.isEmpty()) {
            looked++;
            return null;
        }
        skipped++;
        return fallback;
    }

    /**
     * Only the getBiome call in doAnimateTick is wrapped (the method still runs, with every other mod's injections), so
     * only a handler that sees that lookup conflicts: one aimed at the getBiome call, one that takes the biome holder
     * (a captured local), or one that replaces the method. Other mods' block and fluid animation hooks in the same
     * method (Blueprint's, Sable's) keep this on.
     */
    static String conflicts() {
        java.util.List<ForeignPatches.Hit> bad = new java.util.ArrayList<>();
        for (ForeignPatches.Hit h : ForeignPatches.hits("net/minecraft/client/multiplayer/ClientLevel", java.util.Set.of("doAnimateTick"))) {
            if (h.target().contains("getBiome") || h.desc().contains("Lnet/minecraft/core/Holder;") || h.desc().contains("Biome;")
                    || h.kind().equals("Overwrite") || h.kind().equals("merged") || h.kind().equals("unreadable")) {
                bad.add(h);
            }
        }
        return ForeignPatches.text(bad);
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "ambient biome skip %s: %d lookups skipped, %d done; %d loaded chunks hold particle biomes",
                Feature.AMBIENT_BIOMES.on() ? "on" : "off", skipped, looked, PARTICLE_CHUNKS.size());
    }
}
