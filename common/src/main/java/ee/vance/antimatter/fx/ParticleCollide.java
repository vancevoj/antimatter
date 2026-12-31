package ee.vance.antimatter.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.particlecollide.EntityCollideInvoker;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Set;

import static ee.vance.antimatter.fx.ParticleShell.NO_LARGE;
import static ee.vance.antimatter.fx.ParticleShell.NO_PISTON;

/**
 * Particle collisions ({@code particles.collide}): every moving particle with physics runs
 * {@code Entity.collideBoundingBox(null, motion, box, level, List.of())} once per tick, which allocates an iterator, a
 * cursor, a voxel shape for its box and a list builder, divides twice per visited block and walks the whole box grown
 * by one block. Here the same blocks are visited in the same order with the same tests ({@code BlockCollisions}:
 * corners skipped, face blocks only with a large collision shape, edge blocks only when a moving piston, the box test
 * for full blocks, {@code Shapes.joinIsNotEmpty} for other shapes against the same entity shape), and the shapes found
 * go through vanilla's own {@code collideWithShapes}. With nothing found the motion comes back unchanged, as in
 * vanilla. A local cursor discards edges and faces that cannot pass their tests according to the section palette.
 * An air-only section can be skipped entirely when air has vanilla collision behaviour.
 */
public final class ParticleCollide {
    public static long calls;
    public static long clear;
    public static long hits;
    public static long airSkipped;
    public static long vanilla;
    /** 0 not checked yet, 1 on, -1 stepped aside. */
    private static int ready;
    private static boolean airSkip;
    private static boolean shellSkip;
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();
    private static final ArrayList<VoxelShape> FOUND = new ArrayList<>();
    private static final long MAX_VOLUME = 4096;

    private ParticleCollide() {
    }

    /**
     * {@code Entity.collideBoundingBox(null, vec, bb, level, List.of())}, the same result; null when the caller must
     * run vanilla (another mod owns a bypassed body, off the render thread, a debug world, odd input).
     */
    public static Vec3 collide(Vec3 vec, AABB bb, Level level) {
        if (ready <= 0 && !ready()) {
            return null;
        }
        if (!RenderSystem.isOnRenderThread() || level.isDebug()) {
            vanilla++;
            return null;
        }
        calls++;
        // AABB.expandTowards(vec), then the AABB constructor's min and max
        double ax = bb.minX;
        double ay = bb.minY;
        double az = bb.minZ;
        double bx = bb.maxX;
        double by = bb.maxY;
        double bz = bb.maxZ;
        double vx = vec.x;
        double vy = vec.y;
        double vz = vec.z;
        if (vx < 0.0) {
            ax += vx;
        } else if (vx > 0.0) {
            bx += vx;
        }
        if (vy < 0.0) {
            ay += vy;
        } else if (vy > 0.0) {
            by += vy;
        }
        if (vz < 0.0) {
            az += vz;
        } else if (vz > 0.0) {
            bz += vz;
        }
        double minX = Math.min(ax, bx);
        double minY = Math.min(ay, by);
        double minZ = Math.min(az, bz);
        double maxX = Math.max(ax, bx);
        double maxY = Math.max(ay, by);
        double maxZ = Math.max(az, bz);
        if (!(Math.abs(minX) < 3.0E7 && Math.abs(maxX) < 3.0E7 && Math.abs(minZ) < 3.0E7 && Math.abs(maxZ) < 3.0E7
                && Math.abs(minY) < 1.0E5 && Math.abs(maxY) < 1.0E5)) {
            calls--;
            vanilla++;
            return null; // NaN, infinite or far outside the world: vanilla handles it
        }
        // BlockCollisions' cursor bounds
        int x0 = Mth.floor(minX - 1.0E-7) - 1;
        int x1 = Mth.floor(maxX + 1.0E-7) + 1;
        int y0 = Mth.floor(minY - 1.0E-7) - 1;
        int y1 = Mth.floor(maxY + 1.0E-7) + 1;
        int z0 = Mth.floor(minZ - 1.0E-7) - 1;
        int z1 = Mth.floor(maxZ + 1.0E-7) + 1;
        if ((long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > MAX_VOLUME) {
            calls--;
            vanilla++;
            return null;
        }
        ArrayList<VoxelShape> found = FOUND;
        found.clear();
        VoxelShape entityShape = null;
        BlockPos.MutableBlockPos p = POS;
        CollisionContext ctx = CollisionContext.empty();
        BlockGetter chunk = null;
        int chunkX = Integer.MIN_VALUE;
        int chunkZ = Integer.MIN_VALUE;
        // One section contains the entire query: make exactly the single chunk lookup the cursor would, then
        // shrink the cursor itself. No per-block section or palette checks. A modded getCollisionShape still runs
        // at every position where the two vanilla filters let it run, including interior air.
        int depth = 2;
        boolean local = false;
        if (shellSkip && inTick && ParticleShell.oneSection(x0, x1, y0, y1, z0, z1)) {
            chunkX = x0 >> 4;
            chunkZ = z0 >> 4;
            chunk = level.getChunkForCollisions(chunkX, chunkZ);
            if (chunk == null) {
                clear++;
                return vec;
            }
            if (chunk.getClass() == LevelChunk.class) {
                LevelChunkSection section = section((LevelChunk) chunk, y0);
                if (section == null || section.hasOnlyAir()) {
                    if (airSkip) {
                        airSkipped += (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) - 8;
                        clear++;
                        return vec;
                    }
                    depth = 0;
                } else if (section.getClass() == LevelChunkSection.class) {
                    depth = ParticleShell.depth(sectionFlags(section));
                }
                local = true;
                shellSkipped += ParticleShell.omitted(x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1, depth);
            }
        }

        // Cursor3D order: x fastest, then y, then z. Classify against the original bounds after trimming.
        int iz = ParticleShell.inset(0, depth);
        for (int z = z0 + iz; z <= z1 - iz; z++) {
            int tz = z == z0 || z == z1 ? 1 : 0;
            int iy = ParticleShell.inset(tz, depth);
            for (int y = y0 + iy; y <= y1 - iy; y++) {
                int tzy = tz + (y == y0 || y == y1 ? 1 : 0);
                int ix = ParticleShell.inset(tzy, depth);
                for (int x = x0 + ix; x <= x1 - ix; x++) {
                    int type = tzy + (x == x0 || x == x1 ? 1 : 0);
                    int cx = x >> 4;
                    int cz = z >> 4;
                    if (cx != chunkX || cz != chunkZ) {
                        chunk = level.getChunkForCollisions(cx, cz);
                        chunkX = cx;
                        chunkZ = cz;
                    }
                    if (chunk == null) {
                        continue;
                    }
                    if (!local && airSkip && chunk.getClass() == LevelChunk.class) {
                        LevelChunkSection section = section((LevelChunk) chunk, y);
                        if (section == null || section.hasOnlyAir()) {
                            airSkipped++;
                            continue; // getBlockState returns air here, and air never collides
                        }
                        if (type != 0 && inTick && (sectionFlags(section) & (type == 1 ? NO_LARGE : NO_PISTON)) != 0) {
                            shellSkipped++;
                            continue; // no state in this section passes the face or edge test
                        }
                    }
                    p.set(x, y, z);
                    BlockState state = chunk.getBlockState(p);
                    if ((type != 1 || state.hasLargeCollisionShape()) && (type != 2 || state.is(Blocks.MOVING_PISTON))) {
                        VoxelShape shape = state.getCollisionShape(level, p, ctx);
                        if (shape == Shapes.block()) {
                            if (minX < x + 1.0 && maxX > x && minY < y + 1.0 && maxY > y && minZ < z + 1.0 && maxZ > z) {
                                found.add(shape.move(x, y, z));
                            }
                        } else {
                            VoxelShape moved = shape.move(x, y, z);
                            if (!moved.isEmpty()) {
                                if (entityShape == null) {
                                    entityShape = Shapes.create(new AABB(ax, ay, az, bx, by, bz));
                                }
                                if (Shapes.joinIsNotEmpty(moved, entityShape, BooleanOp.AND)) {
                                    found.add(moved);
                                }
                            }
                        }
                    }
                }
            }
        }
        if (found.isEmpty()) {
            clear++;
            return vec;
        }
        hits++;
        Vec3 out = EntityCollideInvoker.antimatter$collideWithShapes(vec, bb, found);
        found.clear();
        return out;
    }

    /** The section {@code LevelChunk.getBlockState} reads for this y, or null where it returns air. */
    private static LevelChunkSection section(LevelChunk chunk, int y) {
        int i = chunk.getSectionIndex(y);
        LevelChunkSection[] sections = chunk.getSections();
        return i < 0 || i >= sections.length ? null : sections[i];
    }

    // The palette contains every state in the section, sometimes more. With vanilla shapes the proof is
    // reused during the particle tick. With foreign shape hooks only cache the decision to do a full walk.
    private static final ParticleShell SHELL = new ParticleShell();
    private static boolean inTick;
    private static final java.util.IdentityHashMap<LevelChunkSection, Integer> FLAGS = new java.util.IdentityHashMap<>();
    public static long shellSkipped;

    public static void tickBegin() {
        FLAGS.clear();
        inTick = RenderSystem.isOnRenderThread();
    }

    public static void tickEnd() {
        inTick = false;
        FLAGS.clear();
    }

    private static int sectionFlags(LevelChunkSection section) {
        Integer f = FLAGS.get(section);
        if (f == null) {
            f = SHELL.flags(section, airSkip);
            if (airSkip || f == 0) {
                FLAGS.put(section, f);
            }
        }
        return f;
    }

    private static synchronized boolean ready() {
        if (ready != 0) {
            return ready > 0;
        }
        try {
            String own = Foreign.touchingAny(Set.of("collideBoundingBox", "collectColliders", "getBlockCollisions"),
                    "net.minecraft.world.entity.Entity", "net.minecraft.world.level.CollisionGetter", "net.minecraft.world.level.Level",
                    "net.minecraft.client.multiplayer.ClientLevel");
            if (own == null) {
                own = Foreign.touchingAny(Set.of(), "net.minecraft.world.level.BlockCollisions", "net.minecraft.core.Cursor3D");
            }
            if (own != null) {
                ready = -1;
                Guard.disable(Feature.PARTICLE_COLLIDE, "another mod changes block collisions (" + own + ")");
                return false;
            }
            // The two cursor filters run BEFORE getCollisionShape. Changes to that method only prevent the
            // stronger proof that an entire air section can be skipped, including the interior.
            String shell = Foreign.touchingAny(Set.of("getBlockState", "hasOnlyAir", "get", "maybeHas", "hasLargeCollisionShape", "is",
                            "getSectionIndex", "getSections"),
                    "net.minecraft.world.level.chunk.LevelChunk", "net.minecraft.world.level.chunk.LevelChunkSection", "net.minecraft.world.level.chunk.PalettedContainer",
                    "net.minecraft.world.level.block.state.BlockBehaviour", "net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase",
                    "net.minecraft.world.level.block.AirBlock");
            BlockState a = Blocks.AIR.defaultBlockState();
            shellSkip = shell == null && !a.hasLargeCollisionShape() && !a.is(Blocks.MOVING_PISTON);
            String air = Foreign.touchingAny(Set.of("getCollisionShape"),
                    "net.minecraft.world.level.block.state.BlockBehaviour", "net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase",
                    "net.minecraft.world.level.block.AirBlock");
            boolean airDeclares = false;
            for (var m : AirBlock.class.getDeclaredMethods()) {
                airDeclares |= ee.vance.antimatter.platform.Names.is("net.minecraft.world.level.block.state.BlockBehaviour", m.getName(), "getCollisionShape");
            }
            airSkip = shellSkip && air == null && !airDeclares && Blocks.AIR.getClass() == AirBlock.class
                    && a.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty()).isEmpty();
            if (!shellSkip) {
                Log.info("Particle collisions: full cursor (" + (shell != null ? shell : "air filter changed") + ")");
            } else if (!airSkip) {
                Log.info("Particle collisions: trimming faces and edges only (" + (air != null ? air : "air has its own shape") + ")");
            }
            ready = 1;
            return true;
        } catch (Throwable t) {
            ready = -1;
            Guard.fail(Feature.PARTICLE_COLLIDE, t);
            return false;
        }
    }

    private static int checksLeft = 512;
    public static long verified;
    public static long mismatches;

    public static boolean checkNext() {
        return checksLeft > 0;
    }

    /** Fast result against vanilla's for the same call, bit for bit. */
    public static Vec3 checked(Vec3 fast, Vec3 ref) {
        checksLeft--;
        verified++;
        if (Double.doubleToRawLongBits(fast.x) != Double.doubleToRawLongBits(ref.x) || Double.doubleToRawLongBits(fast.y) != Double.doubleToRawLongBits(ref.y)
                || Double.doubleToRawLongBits(fast.z) != Double.doubleToRawLongBits(ref.z)) {
            mismatches++;
            Guard.disable(Feature.PARTICLE_COLLIDE, "result differs from vanilla: " + fast + " vs " + ref);
            return ref;
        } else if (checksLeft == 0) {
            Log.info("Particle collisions: first 512 fast results matched vanilla bit for bit");
        }
        return fast;
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "particle collisions %s: %d fast (%d clear, %d hit), %d air blocks and %d face or edge blocks skipped, %d vanilla, %d checked against vanilla, %d differed",
                ready < 0 || !Feature.PARTICLE_COLLIDE.on() ? "off" : "on", calls, clear, hits, airSkipped, shellSkipped, vanilla, verified, mismatches);
    }
}
