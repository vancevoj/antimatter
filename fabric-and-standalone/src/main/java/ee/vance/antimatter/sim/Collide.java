package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.probe.Watch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import it.unimi.dsi.fastutil.doubles.DoubleList;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Entity movement collisions without shape objects for full blocks (feature sim.collide, T0).
 *
 * <p>Vanilla's {@code Entity.collide} gathers every block shape around a moving entity as a {@code VoxelShape}: for
 * a full block that is {@code Shapes.block().move(x, y, z)}, a new shape with three offset coordinate lists, plus the
 * collision iterator, a cursor, a mutable position, the entity's own shape, an immutable list builder, and for every
 * axis test a coordinate range object. On a server full of mobs and items this is one of the two largest allocation
 * paths and the largest CPU path.
 *
 * <p>Here the same blocks are visited in the same order with the same tests, but a full block is kept as three ints
 * and its collision with the moving box is computed in closed form: exactly the arithmetic {@code VoxelShape.collideX}
 * performs on a moved unit cube (coordinates {@code 0.0 + x} and {@code 1.0 + x}, the same epsilon tests, the same
 * early exits), so every result is bit-identical. Every other shape (stairs, slabs, entities, the world border) goes
 * through vanilla's own {@code VoxelShape} code. The step-up search is reproduced the same way.
 */
public final class Collide {
    private static final int FULL = 0, SHAPE = 1;
    private static int state;
    public static long calls, fullHits, shapeHits;

    private Collide() {
    }

    public static boolean ready() {
        int s = state;
        if (s == 0) {
            s = check();
        }
        return s > 0 && Feature.SIM_COLLIDE.on();
    }

    private static synchronized int check() {
        if (state != 0) {
            return state;
        }
        int s = 1;
        try {
            // Entity: the bodies we replace, plus the calls inside them (a foreign wrap on such a call site is skipped
            // by our path) and the two call sites we wrap ourselves.
            String who = ForeignMixins.touching("net.minecraft.world.entity.Entity",
                    Set.of("collide", "collideBoundingBox", "collectColliders", "collideWithShapes", "collectCandidateStepUpHeights",
                            "getEntityCollisions", "getBlockCollisions", "isInsideCloseToBorder", "findSupportingBlock", "noCollision",
                            "canBeCollidedWith", "canCollideWith"));
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.EntityGetter", Set.of("getEntityCollisions"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.entity.item.ItemEntity", Set.of("noCollision"));
            }
            // Only what a full block skips: its moved shape, VoxelShape's collide arithmetic, the collision iterator,
            // Shapes.collide's loop and AABB.move. Everything else is still called (and keeps other mods' mixins).
            String[][] more = {
                    {"net.minecraft.world.level.BlockCollisions", ""},
                    {"net.minecraft.world.level.CollisionGetter", "getBlockCollisions,noCollision,findSupportingBlock,borderCollision"},
                    {"net.minecraft.world.level.Level", "getBlockCollisions,noCollision,findSupportingBlock,getEntityCollisions"},
                    {"net.minecraft.server.level.ServerLevel", "getBlockCollisions,noCollision,findSupportingBlock,getEntityCollisions"},
                    {"net.minecraft.world.phys.shapes.Shapes", "collide"},
                    {"net.minecraft.world.phys.shapes.VoxelShape", "collide,collideX,move,findIndex,get,getCoords"},
                    {"net.minecraft.world.phys.shapes.ArrayVoxelShape", ""},
                    {"net.minecraft.world.phys.shapes.CubeVoxelShape", ""},
                    {"net.minecraft.world.phys.shapes.OffsetDoubleList", ""},
                    {"net.minecraft.world.phys.AABB", "move"},

                    {"net.minecraft.core.Cursor3D", ""}};
            for (int i = 0; who == null && i < more.length; i++) {
                who = ForeignMixins.touching(more[i][0], more[i][1].isEmpty() ? Set.of() : Set.of(more[i][1].split(",")));
            }
            if (who != null) {
                Guard.disable(Feature.SIM_COLLIDE, "another mod owns part of entity collisions (" + who + ")");
                s = -1;
            } else {
                Log.info("sim.collide: full blocks collide without shape objects");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_COLLIDE, t);
            s = -1;
        }
        state = s;
        return s;
    }

    // ------------------------------------------------------------------ plain block shapes

    /**
     * True when neither the block's 4-argument {@code getCollisionShape} nor its {@code getShape} is overridden below
     * {@code BlockBehaviour}: then its collision shape is {@code hasCollision ? Shapes.block() : Shapes.empty()} for
     * every state, position and context (both defaults are pure).
     */
    private static final ClassValue<Boolean> PLAIN_SHAPE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return declaredIn(type, "getCollisionShape") == net.minecraft.world.level.block.state.BlockBehaviour.class
                    && declaredIn(type, "getShape") == net.minecraft.world.level.block.state.BlockBehaviour.class;
        }
    };

    private static Class<?> declaredIn(Class<?> type, String name) {
        Class<?>[] args = {BlockState.class, BlockGetter.class, BlockPos.class, CollisionContext.class};
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                c.getDeclaredMethod(name, args);
                return c;
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    private static int plainState;

    /** Plain shapes skip BlockStateBase and BlockBehaviour shape calls: their own check (Passable Foliage hooks them). */
    private static boolean plainReady() {
        int s = plainState;
        if (s == 0) {
            synchronized (Collide.class) {
                String who = ForeignMixins.touching("net.minecraft.world.level.block.state.BlockBehaviour", Set.of("getCollisionShape", "getShape"));
                if (who == null) {
                    who = ForeignMixins.touching("net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase", Set.of("getCollisionShape", "getShape"));
                }
                if (who != null) {
                    Log.info("sim.collide: block shapes go through vanilla calls (" + who + ")");
                }
                plainState = s = who == null ? 1 : -1;
            }
        }
        return s > 0;
    }

    static VoxelShape collisionShape(BlockState state, BlockGetter getter, BlockPos pos, CollisionContext context) {
        net.minecraft.world.level.block.Block b = state.getBlock();
        if (plainReady() && PLAIN_SHAPE.get(b.getClass())) {
            return ((ee.vance.antimatter.mixin.simcollide.BlockBehaviourAccess) b).am$hasCollision() ? Shapes.block() : Shapes.empty();
        }
        return state.getCollisionShape(getter, pos, context);
    }

    // ------------------------------------------------------------------ entity collisions

    /** True when the class (or a superclass below Entity) overrides the method: then nothing can be assumed. */
    private static final ClassValue<Boolean> COLLIDABLE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return overrides(type, "canBeCollidedWith", Entity.class);
        }
    };
    private static final ClassValue<Boolean> CUSTOM_COLLIDE_WITH = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return overrides(type, "canCollideWith", Entity.class);
        }
    };

    private static boolean overrides(Class<?> type, String name, Class<?>... args) {
        try {
            return type.getMethod(name, args).getDeclaringClass() != Entity.class;
        } catch (Throwable t) {
            if (!lookupFailed) {
                lookupFailed = true;
                Log.warn("sim.collide: every entity counts as solid, " + name + " is not what it was (" + t + ")");
            }
            return true;
        }
    }

    /** A method asked for by name was not there: the list of solid entities then holds everybody and saves nothing. */
    public static boolean lookupFailed;

    public static long entityCollisionQueries, entityCollisionSkips, collidableWalks;

    /** What the mixin adds to each entity section: its collidable entities in list order (null when none yet). */
    public interface Collidables {
        java.util.ArrayList<Entity> am$collidable();
    }

    public static boolean collidableClass(Entity e) {
        return COLLIDABLE.get(e.getClass());
    }

    private static int walkState;

    /** The per-section collidable lists may replace the full section walk (checked once). */
    private static boolean walkReady() {
        int s = walkState;
        if (s == 0) {
            synchronized (Collide.class) {
                String who = ForeignMixins.touching("net.minecraft.world.level.entity.EntitySection", Set.of("add", "remove"));
                if (who == null) {
                    who = ForeignMixins.touching("net.minecraft.world.level.Level", Set.of("getEntities", "getPartEntities"));
                }
                if (who == null) {
                    who = ForeignMixins.touching("net.minecraft.server.level.ServerLevel", Set.of("getEntities", "getPartEntities"));
                }
                if (who != null) {
                    Log.info("sim.collide: collision queries walk every entity (" + who + ")");
                }
                walkState = s = who == null ? 1 : -1;
            }
        }
        return s > 0 && EntityQuery.ready();
    }

    /**
     * {@code EntityGetter.getEntityCollisions}. Vanilla tests every entity in the box with
     * {@code !isSpectator() && entity.canCollideWith(other)}, which with Entity's own {@code canCollideWith} is
     * {@code other.canBeCollidedWith() && ...}, and {@code canBeCollidedWith()} is a constant false unless a class
     * overrides it (boats, minecarts, shulkers). So entities of classes that do not override it are rejected before the
     * calls; the result list is the same. A mover whose class overrides {@code canCollideWith} (boats, minecarts) gets
     * vanilla's predicate unchanged.
     */
    static List<VoxelShape> entityCollisions(Level level, Entity entity, AABB box) {
        if (entity == null || CUSTOM_COLLIDE_WITH.get(entity.getClass())) {
            return level.getEntityCollisions(entity, box);
        }
        if (box.getSize() < 1.0E-7) {
            return List.of();
        }
        if (Watch.on()) entityCollisionQueries++;
        AABB q = box.inflate(1.0E-7);
        List<Entity> list;
        if (((ee.vance.antimatter.mixin.simcollide.LevelEntitiesInvoker) level).am$entityGetter() instanceof net.minecraft.world.level.entity.LevelEntityGetterAdapter<?> adapter
                && adapter.getClass() == net.minecraft.world.level.entity.LevelEntityGetterAdapter.class && walkReady()) {
            list = collidableWalk(level, adapter, entity, q);
        } else {
            list = level.getEntities(entity, q, e -> {
                if (!COLLIDABLE.get(e.getClass())) {
                    if (Watch.on()) entityCollisionSkips++;
                    return false;
                }
                return !e.isSpectator() && entity.canCollideWith(e);
            });
        }
        if (list.isEmpty()) {
            return List.of();
        }
        com.google.common.collect.ImmutableList.Builder<VoxelShape> builder = com.google.common.collect.ImmutableList.builderWithExpectedSize(list.size());
        for (Entity e : list) {
            builder.add(Shapes.create(e.getBoundingBox()));
        }
        return builder.build();
    }

    /**
     * {@code Level.getEntities(entity, box, predicate)} for the collision predicate, walking only each section's
     * collidable list: the same sections in the same order (vanilla's tree walk), the same entities in the same order
     * among those the predicate can accept, then NeoForge's part entities as vanilla adds them.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<Entity> collidableWalk(Level level, net.minecraft.world.level.entity.LevelEntityGetterAdapter<?> adapter, Entity entity, AABB box) {
        if (Watch.on()) collidableWalks++;
        List<Entity> list = com.google.common.collect.Lists.newArrayList();
        net.minecraft.world.level.entity.EntitySectionStorage<?> storage = ((ee.vance.antimatter.mixin.simcollide.LevelEntityGetterAdapterAccess) adapter).am$sectionStorage();
        it.unimi.dsi.fastutil.longs.Long2ObjectMap<net.minecraft.world.level.entity.EntitySection<?>> sections =
                ((ee.vance.antimatter.mixin.simcollide.EntitySectionStorageAccess) storage).am$sections();
        it.unimi.dsi.fastutil.longs.LongSortedSet ids = ((ee.vance.antimatter.mixin.simcollide.EntitySectionStorageAccess) storage).am$sectionIds();
        int x0 = net.minecraft.core.SectionPos.posToSectionCoord(box.minX - 2.0);
        int y0 = net.minecraft.core.SectionPos.posToSectionCoord(box.minY - 4.0);
        int z0 = net.minecraft.core.SectionPos.posToSectionCoord(box.minZ - 2.0);
        int x1 = net.minecraft.core.SectionPos.posToSectionCoord(box.maxX + 2.0);
        int y1 = net.minecraft.core.SectionPos.posToSectionCoord(box.maxY + 0.0);
        int z1 = net.minecraft.core.SectionPos.posToSectionCoord(box.maxZ + 2.0);
        for (int x = x0; x <= x1; x++) {
            long end = EntityQuery.runEnd(x, z0, z1);
            it.unimi.dsi.fastutil.longs.LongIterator it = EntityQuery.runIterator(ids, x, z0, z1);
            while (it.hasNext()) {
                long key = it.nextLong();
                if (key > end) {
                    break;
                }
                int y = net.minecraft.core.SectionPos.y(key);
                int z = net.minecraft.core.SectionPos.z(key);
                if (y >= y0 && y <= y1 && z >= z0 && z <= z1) {
                    net.minecraft.world.level.entity.EntitySection<?> section = sections.get(key);
                    if (section != null && !section.isEmpty() && section.getStatus().isAccessible()) {
                        java.util.ArrayList<Entity> c = ((Collidables) section).am$collidable();
                        if (c != null) {
                            for (int i = 0; i < c.size(); i++) {
                                Entity e = c.get(i);
                                if (e.getBoundingBox().intersects(box) && e != entity && !e.isSpectator() && entity.canCollideWith(e)) {
                                    list.add(e);
                                }
                            }
                        }
                    }
                }
            }
        }
        for (net.minecraft.world.entity.boss.enderdragon.EnderDragonPart p : level.dragonParts()) {
            if (p != entity && p.parentMob != entity && p.getBoundingBox().intersects(box) && COLLIDABLE.get(p.getClass()) && !p.isSpectator() && entity.canCollideWith(p)) {
                list.add(p);
            }
        }
        return list;
    }

    // ------------------------------------------------------------------ scratch

    /** Collected colliders in vanilla order: a full block as its corner, anything else as a vanilla shape. */
    static final class Shapesink {
        int n;
        byte[] kind = new byte[64];
        int[] bx = new int[64], by = new int[64], bz = new int[64];
        VoxelShape[] shape = new VoxelShape[64];

        void clear() {
            for (int i = 0; i < n; i++) {
                shape[i] = null;
            }
            n = 0;
        }

        private void grow() {
            int c = kind.length * 2;
            kind = Arrays.copyOf(kind, c);
            bx = Arrays.copyOf(bx, c);
            by = Arrays.copyOf(by, c);
            bz = Arrays.copyOf(bz, c);
            shape = Arrays.copyOf(shape, c);
        }

        void full(int x, int y, int z) {
            if (n == kind.length) {
                grow();
            }
            kind[n] = FULL;
            bx[n] = x;
            by[n] = y;
            bz[n] = z;
            n++;
        }

        void other(VoxelShape s) {
            if (n == kind.length) {
                grow();
            }
            kind[n] = SHAPE;
            shape[n] = s;
            n++;
        }
    }

    static final class Scratch {
        final Shapesink main = new Shapesink(), step = new Shapesink();
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        float[] heights = new float[16];
        boolean busy;
        BlockPos best;
        double bestDist;
        VoxelShape boxShape;
        // the sections around the box: x fastest, then z, each with its layers from the bottom up; null where there is only air
        LevelChunkSection[] sections = new LevelChunkSection[8];
        int[] reaches = new int[8];
        int cx0, cz0, sy0, nx, ny, used;

        /** False when the box is very large or a chunk is not a plain one. */
        boolean gather(Level level, int x0, int y0, int z0, int x1, int y1, int z1) {
            cx0 = x0 >> 4;
            cz0 = z0 >> 4;
            sy0 = y0 >> 4;
            nx = (x1 >> 4) - cx0 + 1;
            ny = (y1 >> 4) - sy0 + 1;
            int nz = (z1 >> 4) - cz0 + 1;
            if (nx > 4 || ny > 4 || nz > 4) {
                return false;
            }
            used = nx * ny * nz;
            if (sections.length < used) {
                sections = new LevelChunkSection[64];
                reaches = new int[64];
            }
            int at = 0;
            for (int cz = cz0; cz < cz0 + nz; cz++) {
                for (int cx = cx0; cx < cx0 + nx; cx++) {
                    BlockGetter c = level.getChunkForCollisions(cx, cz);
                    if (c != null && c.getClass() != LevelChunk.class) {
                        forget();
                        return false;
                    }
                    LevelChunk chunk = (LevelChunk) c;
                    for (int sy = sy0; sy < sy0 + ny; sy++, at++) {
                        LevelChunkSection section = null;
                        if (chunk != null) {
                            int i = sy - chunk.getMinSectionY();
                            if (i >= 0 && i < chunk.getSections().length && !chunk.getSection(i).hasOnlyAir()) {
                                section = chunk.getSection(i);
                                reaches[at] = ((SectionMask.Holder) section).am$mask();
                            }
                        }
                        sections[at] = section;
                    }
                }
            }
            return true;
        }

        void forget() {
            Arrays.fill(sections, 0, used, null);
        }
    }

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    /** Shapes come straight from the block. False for an entity whose collision context decides more than that. */
    private static boolean plainContext(Entity entity) {
        return !(entity instanceof net.minecraft.world.entity.vehicle.minecart.AbstractMinecart m && net.minecraft.world.entity.vehicle.minecart.AbstractMinecart.useExperimentalMovement(m.level()));
    }

    // ------------------------------------------------------------------ Entity.collide

    /** {@code Entity.collide(vec)}, or null to run vanilla. */
    public static Vec3 collide(Entity self, Vec3 vec) {
        Scratch s = SCRATCH.get();
        if (s.busy || !plainContext(self)) {
            return null;
        }
        s.busy = true;
        try {
            if (Watch.on()) calls++;
            Level level = self.level();
            AABB aabb = self.getBoundingBox();
            List<VoxelShape> list = entityCollisions(level, self, aabb.expandTowards(vec).expandTowards(0.0, self.maxUpStep(), 0.0));
            Vec3 vec3;
            if (vec.lengthSqr() == 0.0) {
                vec3 = vec;
            } else {
                // collideBoundingBox(this, vec, aabb, level, list)
                collect(s, s.main, self, level, list, aabb.expandTowards(vec));
                vec3 = collideWithShapes(vec, aabb, s.main);
            }
            boolean flag = vec.x != vec3.x;
            boolean flag1 = vec.y != vec3.y;
            boolean flag2 = vec.z != vec3.z;
            boolean flag3 = flag1 && vec.y < 0.0;
            if (self.maxUpStep() > 0.0F && (flag3 || self.onGround()) && (flag || flag2)) {
                AABB aabb1 = flag3 ? aabb.move(0.0, vec3.y, 0.0) : aabb;
                AABB aabb2 = aabb1.expandTowards(vec.x, (double) self.maxUpStep(), vec.z);
                if (!flag3) {
                    aabb2 = aabb2.expandTowards(0.0, -1.0E-5F, 0.0);
                }
                collect(s, s.step, self, level, list, aabb2);
                float f = (float) vec3.y;
                int nh = stepHeights(s, aabb1, s.step, self.maxUpStep(), f);
                for (int h = 0; h < nh; h++) {
                    float f1 = s.heights[h];
                    Vec3 vec31 = collideWithShapes(new Vec3(vec.x, (double) f1, vec.z), aabb1, s.step);
                    if (vec31.horizontalDistanceSqr() > vec3.horizontalDistanceSqr()) {
                        double d0 = aabb.minY - aabb1.minY;
                        return vec31.add(0.0, -d0, 0.0);
                    }
                }
            }
            return vec3;
        } finally {
            s.main.clear();
            s.step.clear();
            s.busy = false;
        }
    }

    /** {@code Entity.collectColliders}: entity shapes, the world border when close, then block collisions. */
    private static void collect(Scratch s, Shapesink out, Entity entity, Level level, List<VoxelShape> collisions, AABB box) {
        out.clear();
        for (int i = 0, n = collisions.size(); i < n; i++) {
            out.other(collisions.get(i));
        }
        WorldBorder border = level.getWorldBorder();
        if (entity != null && border.isInsideCloseToBorder(entity, box)) {
            out.other(border.getCollisionShape());
        }
        blocks(s, out, level, entity, box);
    }

    private static final int COLLECT = 0, ANY = 1, SUPPORT = 2;

    private static void blocks(Scratch s, Shapesink out, Level getter, Entity entity, AABB box) {
        walk(s, COLLECT, out, getter, entity, box);
    }

    /**
     * {@code BlockCollisions} with onlySuffocatingBlocks = false: COLLECT gathers every yielded shape, ANY stops at
     * the first one (returns true), SUPPORT runs {@code findSupportingBlock}'s choice over the yielded positions.
     *
     * <p>The game looks at the box and at a ring of one block around it, for blocks that reach out of their cell. The
     * ring is read only in layers of a section that hold such a block (SectionMask). Same blocks, same order.
     */
    private static boolean walk(Scratch s, int mode, Shapesink out, Level level, Entity entity, AABB box) {
        int x0 = Mth.floor(box.minX - 1.0E-7), x1 = Mth.floor(box.maxX + 1.0E-7);
        int y0 = Mth.floor(box.minY - 1.0E-7), y1 = Mth.floor(box.maxY + 1.0E-7);
        int z0 = Mth.floor(box.minZ - 1.0E-7), z1 = Mth.floor(box.maxZ + 1.0E-7);
        CollisionContext context = entity == null ? CollisionContext.empty() : CollisionContext.of(entity);
        s.boxShape = null;
        if (!Feature.SIM_SECTION_MASK.on() || !s.gather(level, x0 - 1, y0 - 1, z0 - 1, x1 + 1, y1 + 1, z1 + 1)) {
            return walkAll(s, mode, out, level, entity, box, context);
        }
        try {
            for (int z = z0 - 1; z <= z1 + 1; z++) {
                boolean zRing = z < z0 || z > z1;
                int row = ((z >> 4) - s.cz0) * s.nx;
                for (int y = y0 - 1; y <= y1 + 1; y++) {
                    boolean yRing = y < y0 || y > y1;
                    int bit = 1 << (y & 15), layer = (y >> 4) - s.sy0;
                    for (int c = 0; c < s.nx; c++) {
                        int at = (row + c) * s.ny + layer;
                        LevelChunkSection section = s.sections[at];
                        if (section == null) {
                            continue;
                        }
                        int from = Math.max(x0 - 1, s.cx0 + c << 4), to = Math.min(x1 + 1, (s.cx0 + c << 4) + 15);
                        if ((s.reaches[at] & bit) == 0) {
                            if (yRing || zRing) {
                                continue;
                            }
                            from = Math.max(from, x0);
                            to = Math.min(to, x1);
                        }
                        for (int x = from; x <= to; x++) {
                            int type = (x < x0 || x > x1 ? 1 : 0) + (yRing ? 1 : 0) + (zRing ? 1 : 0);
                            if (type == 3) {
                                continue;
                            }
                            BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
                            if (state.isAir() || type == 1 && !state.hasLargeCollisionShape() || type == 2 && !state.is(Blocks.MOVING_PISTON)) {
                                continue;
                            }
                            if (take(s, mode, out, level, entity, box, context, state, x, y, z)) {
                                return true;
                            }
                        }
                    }
                }
            }
            return false;
        } finally {
            s.forget();
        }
    }

    /** The same by the chunk's own block reads, for chunks that are not plain ones and very large boxes. */
    private static boolean walkAll(Scratch s, int mode, Shapesink out, Level level, Entity entity, AABB box, CollisionContext context) {
        int x0 = Mth.floor(box.minX - 1.0E-7) - 1, x1 = Mth.floor(box.maxX + 1.0E-7) + 1;
        int y0 = Mth.floor(box.minY - 1.0E-7) - 1, y1 = Mth.floor(box.maxY + 1.0E-7) + 1;
        int z0 = Mth.floor(box.minZ - 1.0E-7) - 1, z1 = Mth.floor(box.maxZ + 1.0E-7) + 1;
        BlockGetter chunk = null;
        long chunkKey = 0;
        for (int z = z0; z <= z1; z++) {
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    int type = (x == x0 || x == x1 ? 1 : 0) + (y == y0 || y == y1 ? 1 : 0) + (z == z0 || z == z1 ? 1 : 0);
                    if (type == 3) {
                        continue;
                    }
                    long key = ChunkPos.pack(x >> 4, z >> 4);
                    if (chunk == null || chunkKey != key) {
                        chunk = level.getChunkForCollisions(x >> 4, z >> 4);
                        chunkKey = key;
                    }
                    if (chunk == null) {
                        continue;
                    }
                    BlockState state = chunk.getBlockState(s.pos.set(x, y, z));
                    if (type == 1 && !state.hasLargeCollisionShape() || type == 2 && !state.is(Blocks.MOVING_PISTON)) {
                        continue;
                    }
                    if (take(s, mode, out, level, entity, box, context, state, x, y, z)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** One block of the walk: whether its shape meets the box, and what the mode does with it. True ends the walk. */
    private static boolean take(Scratch s, int mode, Shapesink out, Level level, Entity entity, AABB box, CollisionContext context, BlockState state, int x, int y, int z) {
        BlockPos.MutableBlockPos pos = s.pos.set(x, y, z);
        VoxelShape shape = collisionShape(state, level, pos, context), moved = null;
        if (shape == Shapes.block()) {
            if (!box.intersects((double) x, (double) y, (double) z, (double) x + 1.0, (double) y + 1.0, (double) z + 1.0)) {
                return false;
            }
            if (Watch.on()) fullHits++;
        } else {
            if (shape.isEmpty()) {
                return false;
            }
            moved = shape.move((double) x, (double) y, (double) z);
            if (s.boxShape == null) {
                s.boxShape = Shapes.create(box);
            }
            if (!Shapes.joinIsNotEmpty(moved, s.boxShape, BooleanOp.AND)) {
                return false;
            }
            if (Watch.on()) shapeHits++;
        }
        switch (mode) {
            case COLLECT -> {
                if (moved == null) {
                    out.full(x, y, z);
                } else {
                    out.other(moved);
                }
            }
            case ANY -> {
                return true;
            }
            default -> {
                double d1 = pos.distToCenterSqr(entity.position());
                if (d1 < s.bestDist || d1 == s.bestDist && (s.best == null || s.best.compareTo(pos) < 0)) {
                    s.best = pos.immutable();
                    s.bestDist = d1;
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ CollisionGetter.noCollision, findSupportingBlock

    /** {@code CollisionGetter.noCollision(entity, box)}: 1 or 0, or -1 to run vanilla. */
    public static int noCollision(Level level, Entity entity, AABB box) {
        Scratch s = SCRATCH.get();
        if (s.busy || !plainContext(entity)) {
            return -1;
        }
        s.busy = true;
        boolean blocked;
        try {
            if (Watch.on()) calls++;
            blocked = walk(s, ANY, null, level, entity, box);
        } finally {
            s.busy = false;
        }
        if (blocked) {
            return 0;
        }
        if (!entityCollisions(level, entity, box).isEmpty()) {
            return 0;
        }
        if (entity == null) {
            return 1;
        }
        WorldBorder border = level.getWorldBorder();
        VoxelShape b = border.isInsideCloseToBorder(entity, box) ? border.getCollisionShape() : null;
        return b == null || !Shapes.joinIsNotEmpty(b, Shapes.create(box), BooleanOp.AND) ? 1 : 0;
    }

    /** {@code CollisionGetter.findSupportingBlock(entity, box)}, or null to run vanilla. */
    public static java.util.Optional<BlockPos> findSupportingBlock(Level level, Entity entity, AABB box) {
        Scratch s = SCRATCH.get();
        if (s.busy || !plainContext(entity)) {
            return null;
        }
        s.busy = true;
        try {
            if (Watch.on()) calls++;
            s.best = null;
            s.bestDist = Double.MAX_VALUE;
            walk(s, SUPPORT, null, level, entity, box);
            BlockPos best = s.best;
            s.best = null;
            return java.util.Optional.ofNullable(best);
        } finally {
            s.busy = false;
        }
    }

    /**
     * {@code Entity.collideWithShapes}. The box is kept as six doubles and moved with the same arithmetic as
     * {@code AABB.move} and its constructor; an AABB object is made only when a vanilla shape needs one.
     */
    private static Vec3 collideWithShapes(Vec3 delta, AABB bb, Shapesink shapes) {
        if (shapes.n == 0) {
            return delta;
        }
        double[] b = {bb.minX, bb.minY, bb.minZ, bb.maxX, bb.maxY, bb.maxZ};
        double d0 = delta.x;
        double d1 = delta.y;
        double d2 = delta.z;
        if (d1 != 0.0) {
            d1 = collide(Direction.Axis.Y, b, shapes, d1);
            if (d1 != 0.0) {
                move(b, 0.0, d1, 0.0);
            }
        }
        boolean flag = Math.abs(d0) < Math.abs(d2);
        if (flag && d2 != 0.0) {
            d2 = collide(Direction.Axis.Z, b, shapes, d2);
            if (d2 != 0.0) {
                move(b, 0.0, 0.0, d2);
            }
        }
        if (d0 != 0.0) {
            d0 = collide(Direction.Axis.X, b, shapes, d0);
            if (!flag && d0 != 0.0) {
                move(b, d0, 0.0, 0.0);
            }
        }
        if (!flag && d2 != 0.0) {
            d2 = collide(Direction.Axis.Z, b, shapes, d2);
        }
        // where nothing was asked for the game answers 0.0, also for -0.0; what a collision leaves over may be -0.0 itself
        return new Vec3(delta.x == 0.0 ? 0.0 : d0, delta.y == 0.0 ? 0.0 : d1, delta.z == 0.0 ? 0.0 : d2);
    }

    /** {@code AABB.move} followed by the AABB constructor's min and max. */
    private static void move(double[] b, double x, double y, double z) {
        double ax = b[0] + x, ay = b[1] + y, az = b[2] + z, bx = b[3] + x, by = b[4] + y, bz = b[5] + z;
        b[0] = Math.min(ax, bx);
        b[1] = Math.min(ay, by);
        b[2] = Math.min(az, bz);
        b[3] = Math.max(ax, bx);
        b[4] = Math.max(ay, by);
        b[5] = Math.max(az, bz);
    }

    /** {@code Shapes.collide(axis, box, shapes, offset)}. */
    private static double collide(Direction.Axis axis, double[] b, Shapesink shapes, double off) {
        AABB box = null;
        for (int e = 0; e < shapes.n; e++) {
            if (Math.abs(off) < 1.0E-7) {
                return 0.0;
            }
            if (shapes.kind[e] == FULL) {
                off = cube(axis, b, shapes.bx[e], shapes.by[e], shapes.bz[e], off);
            } else {
                if (box == null) {
                    box = new AABB(b[0], b[1], b[2], b[3], b[4], b[5]);
                }
                off = shapes.shape[e].collide(axis, box, off);
            }
        }
        return off;
    }

    /** {@code VoxelShape.findIndex} on a moved unit cube's coordinates {lo, hi}: binary search over [0, 2), minus 1. */
    private static int idx(double v, double lo, double hi) {
        return v < lo ? -1 : (v < hi ? 0 : 1);
    }

    /**
     * {@code VoxelShape.collideX} for {@code Shapes.block().move(x, y, z)}: one full voxel whose coordinates along
     * each axis are {@code 0.0 + p} and {@code 1.0 + p}.
     */
    static double cube(Direction.Axis axis, double[] b, int x, int y, int z, double off) {
        if (Math.abs(off) < 1.0E-7) {
            return 0.0;
        }
        int ai, bi, ci;
        int ap, bp, cp;
        switch (axis) {
            case X -> {
                ai = 0;
                bi = 1;
                ci = 2;
                ap = x;
                bp = y;
                cp = z;
            }
            case Y -> {
                ai = 1;
                bi = 2;
                ci = 0;
                ap = y;
                bp = z;
                cp = x;
            }
            default -> {
                ai = 2;
                bi = 0;
                ci = 1;
                ap = z;
                bp = x;
                cp = y;
            }
        }
        double aLo = 0.0 + (double) ap, aHi = 1.0 + (double) ap;
        double bLo = 0.0 + (double) bp, bHi = 1.0 + (double) bp;
        double cLo = 0.0 + (double) cp, cHi = 1.0 + (double) cp;
        double d0 = b[ai + 3];
        double d1 = b[ai];
        int i = idx(d1 + 1.0E-7, aLo, aHi);
        int j = idx(d0 - 1.0E-7, aLo, aHi);
        int k = Math.max(0, idx(b[bi] + 1.0E-7, bLo, bHi));
        int l = Math.min(1, idx(b[bi + 3] - 1.0E-7, bLo, bHi) + 1);
        int i1 = Math.max(0, idx(b[ci] + 1.0E-7, cLo, cHi));
        int j1 = Math.min(1, idx(b[ci + 3] - 1.0E-7, cLo, cHi) + 1);
        boolean across = k < l && i1 < j1;
        if (off > 0.0) {
            if (j + 1 < 1 && across) {
                double d2 = aLo - d0;
                if (d2 >= -1.0E-7) {
                    off = Math.min(off, d2);
                }
                return off;
            }
        } else if (off < 0.0) {
            if (i - 1 >= 0 && across) {
                double d3 = aHi - d1;
                if (d3 <= 1.0E-7) {
                    off = Math.max(off, d3);
                }
                return off;
            }
        }
        return off;
    }

    /** {@code Entity.collectCandidateStepUpHeights}: distinct heights (by float bits), sorted. */
    private static int stepHeights(Scratch s, AABB box, Shapesink colliders, float deltaY, float maxUpStep) {
        int n = 0;
        for (int e = 0; e < colliders.n; e++) {
            if (colliders.kind[e] == FULL) {
                int by = colliders.by[e];
                for (int c = 0; c < 2; c++) {
                    double d0 = (c == 0 ? 0.0 : 1.0) + (double) by;
                    float f = (float) (d0 - box.minY);
                    if (!(f < 0.0F) && f != maxUpStep) {
                        if (f > deltaY) {
                            break;
                        }
                        n = addHeight(s, n, f);
                    }
                }
            } else {
                DoubleList coords = colliders.shape[e].getCoords(Direction.Axis.Y);
                for (int c = 0, m = coords.size(); c < m; c++) {
                    double d0 = coords.getDouble(c);
                    float f = (float) (d0 - box.minY);
                    if (!(f < 0.0F) && f != maxUpStep) {
                        if (f > deltaY) {
                            break;
                        }
                        n = addHeight(s, n, f);
                    }
                }
            }
        }
        Arrays.sort(s.heights, 0, n);
        return n;
    }

    private static int addHeight(Scratch s, int n, float f) {
        int bits = Float.floatToIntBits(f);
        for (int i = 0; i < n; i++) {
            if (Float.floatToIntBits(s.heights[i]) == bits) {
                return n;
            }
        }
        if (n == s.heights.length) {
            s.heights = Arrays.copyOf(s.heights, n * 2);
        }
        s.heights[n] = f;
        return n + 1;
    }
}
