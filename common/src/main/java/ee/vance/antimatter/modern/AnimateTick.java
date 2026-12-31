package ee.vance.antimatter.modern;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.sim.ForeignMixins;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.attribute.AmbientParticle;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.LegacyRandomSource;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Twenty times a second the game picks 1334 places around the player and asks the block there whether it wants to show
 * something (a torch its smoke, leaves their drops), whether there is a fluid, and whether the biome has particles in
 * its air. Nearly always the answer is no. Here the same places are drawn from the same random numbers, places that
 * cannot answer anything are passed over with a look at their section, and for all others the random numbers are wound
 * back and the game does the place itself. Same numbers, same blocks asked in the same order, same end state.
 */
public final class AnimateTick {
    private static final long MUL = 25214903917L, ADD = 11L, MASK = (1L << 48) - 1;
    private static final int KNOWN = 1, BLOCKS = 2, AIR = 4, ALWAYS = 8;
    private static final byte DULL = 1, LIVELY = 2;

    private static final byte[] kinds = new byte[125];
    private static final LevelChunkSection[] sections = new LevelChunkSection[125], airs = new LevelChunkSection[125];
    private static final LevelChunk[] chunks = new LevelChunk[25];
    private static final Map<Class<?>, Boolean> LIVE = new IdentityHashMap<>();

    private static Holder<Biome>[] biomes = holders(8);
    @SuppressWarnings("unchecked")
    private static List<AmbientParticle>[] ambients = new List[8];
    private static int biomeCount;
    private static boolean airEverywhere;

    private static int state;

    private AnimateTick() {
    }

    @SuppressWarnings("unchecked")
    private static Holder<Biome>[] holders(int n) {
        return new Holder[n];
    }

    /** All of one tick's places; false: the game does it. */
    public static boolean run(ClientLevel level, int xt, int yt, int zt, Block marker) {
        if (!Feature.CLIENT_ANIMATE.on() || (state == 0 ? check() : state) < 0 || level.getRandom().getClass() != LegacyRandomSource.class) return false;
        LegacyRandomSource r = (LegacyRandomSource) level.getRandom();
        try {
            begin(level);
            all(level, r, RandomSource.createThreadLocalInstance(), xt, yt, zt, marker, 0, 1334);
            return true;
        } catch (net.minecraft.ReportedException e) {
            throw e; // what the game does with a broken block
        } catch (Throwable t) {
            Guard.fail(Feature.CLIENT_ANIMATE, t);
            return true;
        } finally {
            Arrays.fill(chunks, null);
            Arrays.fill(sections, null);
            Arrays.fill(airs, null);
        }
    }

    /** Another mod adds effects to every place or every block (its patch in the game's own methods): then every place is asked, by the game. */
    private static synchronized int check() {
        if (state != 0) return state;
        String who = ForeignMixins.touching("net.minecraft.client.multiplayer.ClientLevel", Set.of("animateTick", "doAnimateTick", "trySpawnDripParticles", "getMarkerParticleTarget"));
        if (who == null) who = ForeignMixins.touching("net.minecraft.world.level.block.Block", Set.of("animateTick"));
        if (who == null) who = ForeignMixins.touching("net.minecraft.world.level.material.FluidState", Set.of("animateTick", "isEmpty", "getDripParticle"));
        if (who != null) Log.info("tick.blockEffects: off, another mod adds to the effects around the player (" + who + ")");
        return state = who == null ? 1 : -1;
    }

    private static void begin(ClientLevel level) {
        Arrays.fill(kinds, (byte) 0);
        biomeCount = 0;
        airEverywhere = !level.environmentAttributes().getDimensionValue(EnvironmentAttributes.AMBIENT_PARTICLES).isEmpty();
    }

    private static void all(ClientLevel level, LegacyRandomSource r, RandomSource animate, int xt, int yt, int zt, Block marker, int from, int to) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int cx = xt - 31 >> 4, cy = yt - 31 >> 4, cz = zt - 31 >> 4;
        long s = r.seed.get();
        for (int i = from; i < to; i++) {
            int up = (i & 1) == 0 ? 44 : 43; // the top 4 or 5 of 48 bits: what nextInt(16) and nextInt(32) return
            long a = s * MUL + ADD & MASK, b = a * MUL + ADD & MASK, c = b * MUL + ADD & MASK, d = c * MUL + ADD & MASK, e = d * MUL + ADD & MASK, f = e * MUL + ADD & MASK;
            int x = xt + (int) (a >>> up) - (int) (b >>> up), y = yt + (int) (c >>> up) - (int) (d >>> up), z = zt + (int) (e >>> up) - (int) (f >>> up);
            int at = ((x >> 4) - cx) * 25 + ((y >> 4) - cy) * 5 + (z >> 4) - cz, kind = kinds[at];
            if (kind == 0) kind = kinds[at] = look(level, at, x >> 4, y >> 4, z >> 4, marker);
            if (kind == KNOWN) {
                s = f;
                continue;
            }
            if ((kind & ALWAYS) == 0) {
                BlockState state = null;
                if ((kind & BLOCKS) != 0) {
                    state = sections[at].getBlockState(x & 15, y & 15, z & 15);
                }
                if (state == null || dull(state) && (marker == null || state.getBlock() != marker)) {
                    if ((kind & AIR) == 0) {
                        s = f;
                        continue;
                    }
                    long after = air(level, at, state, pos.set(x, y, z), f);
                    if (after >= 0) {
                        s = after;
                        continue;
                    }
                }
            }
            r.seed.set(s);
            level.doAnimateTick(xt, yt, zt, (i & 1) == 0 ? 16 : 32, animate, marker, pos);
            s = r.seed.get();
        }
        r.seed.set(s);
    }

    /** Whether the state's block and fluid never do anything when they are asked. */
    private static boolean dull(BlockState state) {
        byte k = state.antimatter$animates;
        if (k == 0) state.antimatter$animates = k = state.getFluidState().isEmpty() && !lively(state.getBlock()) ? DULL : LIVELY;
        return k == DULL;
    }

    private static boolean lively(Block b) {
        Boolean k = LIVE.get(b.getClass());
        if (k == null) {
            try {
                k = b.getClass().getMethod("animateTick", BlockState.class, Level.class, BlockPos.class, RandomSource.class).getDeclaringClass() != Block.class;
            } catch (ReflectiveOperationException e) {
                k = true;
            }
            LIVE.put(b.getClass(), k);
        }
        return k;
    }

    /** What a section can answer at all. */
    private static byte look(ClientLevel level, int at, int cx, int cy, int cz, Block marker) {
        int column = at / 25 * 5 + at % 5;
        LevelChunk chunk = chunks[column];
        if (chunk == null) chunk = chunks[column] = level.getChunk(cx, cz);
        if (chunk instanceof EmptyLevelChunk) return KNOWN | ALWAYS;
        LevelChunkSection[] all = chunk.getSections();
        int i = chunk.getSectionIndexFromSectionY(cy), kind = KNOWN;
        if (i >= 0 && i < all.length && !all[i].hasOnlyAir()) {
            sections[at] = all[i];
            if (marker != null || blocks(all[i])) kind |= BLOCKS;
        }
        LevelChunkSection air = all[Math.clamp(i, 0, all.length - 1)];
        if (airEverywhere || air.getBiomes().maybeHas(h -> h.value().getAttributes().contains(EnvironmentAttributes.AMBIENT_PARTICLES))) {
            kind |= AIR;
            airs[at] = air;
            if (sections[at] != null) kind |= BLOCKS; // full blocks have no air
        }
        return (byte) kind;
    }

    /** Whether any state of the section's palette can answer. A palette only grows, so the answer holds as long as its size does. */
    private static boolean blocks(LevelChunkSection s) {
        PalettedContainer.Data<BlockState> data = s.getStates().data;
        int size = data.palette().getSize();
        if (s.antimatter$animData == data && s.antimatter$animSize >> 1 == size) return (s.antimatter$animSize & 1) != 0;
        boolean any = data.palette().maybeHas(state -> !dull(state));
        s.antimatter$animData = data;
        s.antimatter$animSize = size << 1 | (any ? 1 : 0);
        return any;
    }

    /** The biome's particles at a place whose block is dull: the random state after nobody appeared, or below 0: one appears, the game does it. */
    private static long air(ClientLevel level, int at, BlockState state, BlockPos pos, long s) {
        if (state != null && state.isCollisionShapeFullBlock(level, pos)) return s;
        int y = Math.clamp(pos.getY(), level.getMinY(), level.getMaxY());
        Holder<Biome> b = airs[at].getBiome(pos.getX() & 15, y & 15, pos.getZ() & 15);
        int k = 0;
        while (k < biomeCount && biomes[k] != b) k++;
        if (k == biomeCount) { // the same all over the biome for this tick
            if (k == biomes.length) {
                biomes = Arrays.copyOf(biomes, k * 2);
                ambients = Arrays.copyOf(ambients, k * 2);
            }
            biomes[k] = b;
            ambients[k] = level.environmentAttributes().getValue(EnvironmentAttributes.AMBIENT_PARTICLES, pos);
            biomeCount++;
        }
        List<AmbientParticle> list = ambients[k];
        for (int i = 0, n = list.size(); i < n; i++) {
            s = s * MUL + ADD & MASK;
            if ((int) (s >> 24) * 5.9604645E-8F <= list.get(i).probability()) return -1;
        }
        return s;
    }

    /** New blocks came into the section from a packet: its palette may have been filled anew. */
    public static void refilled(LevelChunkSection s) {
        s.antimatter$animData = null;
    }
}
