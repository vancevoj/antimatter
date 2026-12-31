package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Block entity tick dispatch fast path (feature sim.beDispatch, T0).
 *
 * <p>For every ticking block entity, every tick, vanilla asks twice whether its chunk ticks: once in
 * {@code Level.tickBlockEntities} ({@code shouldTickBlocksAt}: a hash lookup in the ticking ticket tracker) and once
 * in {@code BoundTickingBlockEntity.tick} ({@code LevelChunk.isTicking}: world border, the chunk holder's full status
 * and a hash lookup in the entity manager). Block entities sit in the ticker list chunk by chunk, so the same chunk
 * is asked hundreds of times in a row. Then {@code BlockEntityType.isValid(state)} probes a set with the same state
 * every tick.
 *
 * <p>Here the chunk answers are remembered for the last chunk and reused while nothing that feeds them changed: an
 * epoch counter moves on every write to the ticking tracker's levels, to any chunk holder's ticket level, and to the
 * entity manager's chunk load statuses (the only inputs). The world border is still checked per block entity, as
 * vanilla does. The validity answer is remembered per block entity for the last state that was valid
 * ({@code isValid} is a pure function of the state's block). Exact by construction; steps aside when another mod's
 * mixin touches any of these methods.
 */
public final class BeDispatch {
    /** Moves whenever a ticking level, ticket level or entity load status changes anywhere on the server. */
    public static long epoch;

    private static int state;
    public static long chunkHits, chunkMisses, validHits;

    // Level.shouldTickBlocksAt memo (server thread only: only server levels are memoized).
    private static Level tickLevel;
    private static long tickKey = Long.MIN_VALUE, tickEpoch = -1;
    private static boolean tickValue;

    // LevelChunk.isTicking memo, without the world border part.
    private static LevelChunk tickingChunk;
    private static long tickingEpoch = -1;
    private static boolean tickingValue;

    private BeDispatch() {
    }

    public static boolean ready() {
        int s = state;
        if (s == 0) {
            s = check();
        }
        return s > 0 && Feature.SIM_BE_DISPATCH.on();
    }

    private static synchronized int check() {
        if (state != 0) {
            return state;
        }
        int s = 1;
        try {
            // Bodies we skip on a remembered answer: shouldTickBlocksAt, isTicking (and what it reads), isValid.
            String who = ForeignMixins.touching("net.minecraft.world.level.Level", Set.of("shouldTickBlocksAt"));
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.server.level.ServerLevel", Set.of("shouldTickBlocksAt", "areEntitiesLoaded", "inBlockTickingRange", "getDistanceManager"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.chunk.LevelChunk", Set.of("isTicking", "getFullStatus", "isWithinBounds", "isOrAfter", "getWorldBorder", "areEntitiesLoaded"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.block.entity.BlockEntityType", Set.of("isValid"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.server.level.DistanceManager", Set.of("inBlockTickingRange", "isBlockTicking"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.entity.PersistentEntitySectionManager", Set.of("areEntitiesLoaded"));
            }
            // Calls we wrap: another mod wrapping or redirecting the same call could make its answer depend on more
            // than the chunk; injections elsewhere in these methods are harmless.
            if (who == null) {
                who = ForeignMixins.touchingCall("net.minecraft.world.level.Level", "tickBlockEntities", Set.of("shouldTickBlocksAt"));
            }
            if (who == null) {
                who = ForeignMixins.touchingCall("net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity", "tick", Set.of("isTicking", "isValid"));
            }
            if (who != null) {
                Guard.disable(Feature.SIM_BE_DISPATCH, "another mod owns part of block entity dispatch (" + who + ")");
                s = -1;
            } else {
                Log.info("sim.beDispatch: block entity chunk checks are remembered per chunk");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_BE_DISPATCH, t);
            s = -1;
        }
        state = s;
        return s;
    }

    /** {@code Level.shouldTickBlocksAt(pos)} in the ticker loop: 1 or 0, or -1 for "ask vanilla". */
    public static int shouldTick(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel)) {
            return -1;
        }
        long key = ChunkPos.asLong(pos);
        if (level == tickLevel && key == tickKey && epoch == tickEpoch) {
            chunkHits++;
            return tickValue ? 1 : 0;
        }
        return -1;
    }

    public static void rememberShouldTick(Level level, BlockPos pos, boolean value) {
        if (level instanceof ServerLevel) {
            chunkMisses++;
            tickLevel = level;
            tickKey = ChunkPos.asLong(pos);
            tickEpoch = epoch;
            tickValue = value;
        }
    }

    /**
     * {@code LevelChunk.isTicking(pos)}: world border per position, the rest per chunk. Returns 1 or 0, or -1 for
     * "ask vanilla" (client levels, a position outside this chunk).
     */
    public static int isTicking(LevelChunk chunk, BlockPos pos) {
        Level level = chunk.getLevel();
        if (!(level instanceof ServerLevel serverLevel)) {
            return -1;
        }
        ChunkPos cp = chunk.getPos();
        if (SectionCoord.of(pos.getX()) != cp.x || SectionCoord.of(pos.getZ()) != cp.z) {
            return -1;
        }
        if (!level.getWorldBorder().isWithinBounds(pos)) {
            return 0;
        }
        if (chunk == tickingChunk && epoch == tickingEpoch) {
            chunkHits++;
            return tickingValue ? 1 : 0;
        }
        chunkMisses++;
        boolean v = chunk.getFullStatus().isOrAfter(FullChunkStatus.BLOCK_TICKING) && serverLevel.areEntitiesLoaded(cp.toLong());
        tickingChunk = chunk;
        tickingEpoch = epoch;
        tickingValue = v;
        return v ? 1 : 0;
    }

    /** Forget everything (server stop, so no level or chunk is kept alive). */
    public static void clear() {
        tickLevel = null;
        tickingChunk = null;
        epoch++;
    }

    public static List<String> lines() {
        long all = chunkHits + chunkMisses;
        return List.of(String.format(Locale.ROOT, "Block entity dispatch (sim.beDispatch %s): chunk checks %d, %.1f%% remembered; validity checks remembered %d",
                Feature.SIM_BE_DISPATCH.on() ? "on" : "off", all, all == 0 ? 0 : 100.0 * chunkHits / all, validHits));
    }

    private static final class SectionCoord {
        static int of(int block) {
            return block >> 4;
        }
    }
}
