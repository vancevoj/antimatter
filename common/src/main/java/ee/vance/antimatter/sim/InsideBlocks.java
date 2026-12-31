package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.probe.Watch;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.debug.DebugSubscriptions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;

import java.util.List;
import java.util.function.BooleanSupplier;

/** What every living entity asks about the blocks it stands in, answered from the layer masks (SectionMask) or without streams. */
public final class InsideBlocks {
    /** The game's collector of effects: whether anything was put in since it last emptied its step. */
    public interface Collector {
        boolean am$pending();
    }

    public static long asked, skipped;
    private static final double EDGE = 1.0E-4;

    /** The entity reacts to blocks itself (players for advancements, ender pearls), so every block counts. */
    private static final ClassValue<Boolean> OWN_REACTION = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> c = type; c != null && c != Entity.class; c = c.getSuperclass()) {
                try {
                    c.getDeclaredMethod("onInsideBlock", BlockState.class, BooleanSupplier.class);
                    return true;
                } catch (NoSuchMethodException e) {
                    // look further up
                } catch (Throwable t) {
                    return true;
                }
            }
            return false;
        }
    };

    private InsideBlocks() {
    }

    /**
     * No block on the way of these movements does anything to an entity, so the game's walk through all of them would
     * change nothing ({@code size}: the box around the entity where it is now). Effects of an earlier walk that are still in their step keep the walk: it decides their order.
     */
    public static boolean nothing(Entity e, List<Entity.Movement> movements, Collector collector, AABB size) {
        if (!Feature.SIM_SECTION_MASK.on() || collector.am$pending() || movements.isEmpty() || OWN_REACTION.get(e.getClass())) return false;
        Level level = e.level();
        if (level instanceof ServerLevel s && s.getServer().debugSubscribers().hasAnySubscriberFor(DebugSubscriptions.ENTITY_BLOCK_INTERSECTIONS)) return false;
        if (!e.isAlive()) return true; // the game's walk ends before it reads its first block (and so loads no chunk for it)
        if (Watch.on()) asked++;
        Vec3 at = e.position();
        double x0 = Double.POSITIVE_INFINITY, y0 = x0, z0 = x0, x1 = Double.NEGATIVE_INFINITY, y1 = x1, z1 = x1;
        for (int i = 0, n = movements.size(); i < n; i++) {
            Entity.Movement m = movements.get(i);
            Vec3 a = m.from(), b = m.to();
            x0 = Math.min(x0, Math.min(a.x, b.x));
            y0 = Math.min(y0, Math.min(a.y, b.y));
            z0 = Math.min(z0, Math.min(a.z, b.z));
            x1 = Math.max(x1, Math.max(a.x, b.x));
            y1 = Math.max(y1, Math.max(a.y, b.y));
            z1 = Math.max(z1, Math.max(a.z, b.z));
        }
        x0 += size.minX - at.x - EDGE;
        y0 += size.minY - at.y - EDGE;
        z0 += size.minZ - at.z - EDGE;
        x1 += size.maxX - at.x + EDGE;
        y1 += size.maxY - at.y + EDGE;
        z1 += size.maxZ - at.z + EDGE;
        if (!(x1 - x0 < 32 && y1 - y0 < 32 && z1 - z0 < 32)) return false;
        boolean none = noneReacts(level, Mth.floor(x0), Mth.floor(y0), Mth.floor(z0), Mth.floor(x1), Mth.floor(y1), Mth.floor(z1));
        if (none && Watch.on()) skipped++;
        return none;
    }

    /** No block in these layers holds a fluid (a fluid counts as a block that reacts). All chunks here are loaded. */
    public static boolean noFluid(Level level, int x0, int y0, int z0, int x1, int y1, int z1) {
        return Feature.SIM_SECTION_MASK.on() && x1 - x0 < 64 && z1 - z0 < 64 && noneReacts(level, x0, y0, z0, x1, y1, z1);
    }

    private static boolean noneReacts(Level level, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
            for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
                // only the game's own walk may load a chunk: it may touch no block at all where this box does
                ChunkAccess there = level.getChunk(cx, cz, ChunkStatus.FULL, false);
                if (there == null || there.getClass() != LevelChunk.class) return false;
                LevelChunk chunk = (LevelChunk) there;
                LevelChunkSection[] sections = chunk.getSections();
                for (int sy = y0 >> 4, base = chunk.getMinSectionY(); sy <= y1 >> 4; sy++) {
                    int i = sy - base;
                    if (i < 0 || i >= sections.length || sections[i].hasOnlyAir()) continue;
                    int from = sy == y0 >> 4 ? y0 & 15 : 0, to = sy == y1 >> 4 ? y1 & 15 : 15;
                    if ((((SectionMask.Holder) sections[i]).am$mask() >>> 16 & (2 << to) - (1 << from)) != 0) return false;
                }
            }
        }
        return true;
    }

    /** {@code Entity.isInWall} as three loops: the same blocks in the same order, no stream. */
    public static boolean inWall(Entity e) {
        float width = e.getBbWidth() * 0.8F;
        AABB eye = AABB.ofSize(e.getEyePosition(), width, 1.0E-6, width);
        Level level = e.level();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int x0 = Mth.floor(eye.minX), y0 = Mth.floor(eye.minY), z0 = Mth.floor(eye.minZ), x1 = Mth.floor(eye.maxX), y1 = Mth.floor(eye.maxY), z1 = Mth.floor(eye.maxZ);
        for (int z = z0; z <= z1; z++) {
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    BlockState state = level.getBlockState(pos.set(x, y, z));
                    if (!state.isAir() && state.isSuffocating(level, pos)
                            && Shapes.joinIsNotEmpty(state.getCollisionShape(level, pos).move(pos), Shapes.create(eye), BooleanOp.AND)) return true;
                }
            }
        }
        return false;
    }

    public static String stats() {
        return "blocks around entities: " + asked + " walks asked, " + skipped + " had nothing that reacts";
    }
}
