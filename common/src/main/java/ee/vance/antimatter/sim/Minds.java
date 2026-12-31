package ee.vance.antimatter.sim;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.RemoveBlockGoal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** Small questions minds ask very often, answered from what is at hand (sim.brain). */
public final class Minds {
    /** What the patch adds to a brain: the workplace it remembers, or null. */
    public interface JobSite {
        GlobalPos am$jobSite();
    }

    private Minds() {
    }

    public static boolean worksAt(LivingEntity e, GlobalPos pos) {
        GlobalPos own = ((JobSite) e.getBrain()).am$jobSite();
        return own != null && pos.equals(own);
    }

    private static final ClassValue<Boolean> OWN_TARGET = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                for (Class<?> c = type; c != RemoveBlockGoal.class; c = c.getSuperclass()) {
                    for (var m : c.getDeclaredMethods()) if (m.getName().equals("isValidTarget") || m.getName().equals("findNearestBlock")) return true;
                }
                return RemoveBlockGoal.class.getDeclaredMethod("isValidTarget", LevelReader.class, BlockPos.class) == null;
            } catch (Throwable t) {
                return true;
            }
        }
    };

    /**
     * No section within reach has the block a mob wants to trample (turtle eggs, for every zombie) in its palette, so the
     * game's search through some 16000 places would find nothing.
     */
    public static boolean noneToRemove(RemoveBlockGoal goal, Level level, BlockPos at, Block block, int range, int up) {
        if (OWN_TARGET.get(goal.getClass())) return false;
        int r = range - 1;
        for (int cx = at.getX() - r >> 4; cx <= at.getX() + r >> 4; cx++) {
            for (int cz = at.getZ() - r >> 4; cz <= at.getZ() + r >> 4; cz++) {
                ChunkAccess chunk = level.getChunk(cx, cz, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int sy = at.getY() - up - 1 >> 4; sy <= at.getY() + up - 1 >> 4; sy++) {
                    int i = chunk.getSectionIndexFromSectionY(sy);
                    if (i >= 0 && i < sections.length && !sections[i].hasOnlyAir() && sections[i].maybeHas(state -> state.is(block))) return false;
                }
            }
        }
        return true;
    }
}
