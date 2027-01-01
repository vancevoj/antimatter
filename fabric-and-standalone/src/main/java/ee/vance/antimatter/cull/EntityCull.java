package ee.vance.antimatter.cull;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.cull.LevelRendererCullAccess;
import ee.vance.antimatter.mixin.cull.ViewAreaCullAccess;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.phys.AABB;

import java.lang.reflect.Method;

/**
 * Entity occlusion by the terrain's own visibility ({@code render.entityCull}).
 *
 * <p>Vanilla draws every entity inside the frustum and render distance whose section was compiled once, even when
 * the occlusion graph (the breadth-first walk through open section faces that decides which terrain sections are
 * drawn) never reached that section: mobs in closed caves under the player, behind a mountain, in the next valley.
 * Here an entity is skipped when none of the sections its culling box touches is in this frame's
 * {@code visibleSections}, the exact list vanilla draws terrain from. The rule is "an entity draws where its terrain
 * draws".
 *
 * <p>Always drawn (vanilla decides alone): entities that can show through walls or beyond their box: glowing
 * (outline pass), custom outline rendering, a custom name (name tags draw see-through), players, the camera entity,
 * leashed entities (the leash reaches the holder), fishing hooks (the line reaches the player), display entities
 * (scaled far beyond their box), {@code noCulling} entities, and every entity whose renderer overrides
 * {@code shouldRender} (beams, attachments, modded visibility rules). A frame without a visible section list (another
 * terrain renderer, nothing compiled yet) culls nothing.
 */
public final class EntityCull {
    private static int pass;
    private static int stampedPass = -1;
    private static int[] stamp = new int[0];
    private static boolean usable;
    private static ViewAreaCullAccess viewArea;
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();

    // stats, render thread
    private static long frameTested;
    private static long frameCulled;
    private static long sumTested;
    private static long sumCulled;
    private static long frames;
    private static double lastTested;
    private static double lastCulled;

    private static final ClassValue<Boolean> PLAIN_RENDERER = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                Method m = type.getMethod("shouldRender", Entity.class, Frustum.class, double.class, double.class, double.class);
                return m.getDeclaringClass() == EntityRenderer.class;
            } catch (Throwable t) {
                return false;
            }
        }
    };

    private EntityCull() {
    }

    private static int terrainPass = -1;

    /** {@code renderSectionLayer} ran in this pass: the visible list is what the terrain is drawn from. */
    public static void terrainDrawn() {
        terrainPass = pass;
    }

    /** {@code LevelRenderer.renderLevel} HEAD: a new pass (the visible list is read lazily at the first entity). */
    public static void newPass() {
        pass++;
        if (frameTested > 0 || frameBeTested > 0) {
            sumTested += frameTested;
            sumCulled += frameCulled;
            sumSlab += frameSlabCulled;
            sumBeTested += frameBeTested;
            sumBeCulled += frameBeCulled;
            frameTested = frameCulled = frameSlabCulled = frameBeTested = frameBeCulled = 0;
            if (++frames == 240) {
                lastTested = sumTested / 240.0;
                lastCulled = sumCulled / 240.0;
                lastSlab = sumSlab / 240.0;
                lastBeTested = sumBeTested / 240.0;
                lastBeCulled = sumBeCulled / 240.0;
                sumTested = sumCulled = sumSlab = sumBeTested = sumBeCulled = frames = 0;
                if (ENTITY_RETRY.size() > 4096) {
                    ENTITY_RETRY.clear();
                    ENTITY_FAILS.clear();
                }
                if (BE_RETRY.size() > 16384) {
                    BE_RETRY.clear();
                    BE_FAILS.clear();
                }
                if (BE_HINT.size() > 16384) {
                    BE_HINT.clear();
                }
            }
        }
    }

    /** True when vanilla would draw the entity but none of its sections has terrain drawn this frame. */
    public static boolean hidden(LevelRenderer lr, EntityRenderDispatcher dispatcher, Entity e) {
        try {
            if (stampedPass != pass) {
                stamp(lr);
            }
            if (!usable) {
                return false;
            }
            frameTested++;
            if (e.noCulling) {
                return false;
            }
            AABB box = e.getBoundingBoxForCulling();
            if (box.hasNaN()) {
                return false;
            }
            if (Feature.OLED_ENTITIES.on() && ee.vance.antimatter.oled.OledEntities.sealedHidden(dispatcher, e, box)) {
                return occluded(dispatcher, e); // stage 0: the camera is sealed in and no open block touches the box
            }
            int x0 = Mth.floor(box.minX - 0.5) >> 4;
            int y0 = Mth.floor(box.minY - 0.5) >> 4;
            int z0 = Mth.floor(box.minZ - 0.5) >> 4;
            int x1 = Mth.floor(box.maxX + 0.5) >> 4;
            int y1 = Mth.floor(box.maxY + 0.5) >> 4;
            int z1 = Mth.floor(box.maxZ + 0.5) >> 4;
            if ((long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > 64) {
                return false;
            }
            int[] st = stamp;
            int ps = mark;
            for (int sx = x0; sx <= x1; sx++) {
                for (int sy = y0; sy <= y1; sy++) {
                    for (int sz = z0; sz <= z1; sz++) {
                        SectionRenderDispatcher.RenderSection rs = viewArea.antimatter$sectionAt(POS.set(sx << 4, sy << 4, sz << 4));
                        if (rs == null) {
                            return false; // outside the section grid (above or below the world): vanilla decides
                        }
                        BlockPos o = rs.getOrigin();
                        if (o.getX() != sx << 4 || o.getY() != sy << 4 || o.getZ() != sz << 4) {
                            return false; // the ring buffer holds another section there: beyond the grid
                        }
                        if (rs.index < st.length && st[rs.index] == ps) {
                            // a drawn section: try the block-level proof (terrain between the eye and the box)
                            return slabStage(dispatcher, e, box);
                        }
                    }
                }
            }
            // occluded: now the (rarer, costlier) checks for entities that may show beyond their terrain
            return occluded(dispatcher, e);
        } catch (Throwable t) {
            Guard.fail(Feature.ENTITY_CULL, t);
            return false;
        }
    }

    // ---- stage 2: block-level proof (see SlabProof), for entities and block entities in drawn sections ----
    private static final SlabProof PROOF = new SlabProof();
    /** Next pass to try an entity that had no proof (proofs are retried every SLAB_RETRY passes; skipping a try only draws). */
    private static final it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap ENTITY_RETRY = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap();
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap BE_RETRY = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private static final int SLAB_RETRY = 8;
    /**
     * Failed proofs in a row per entity or block entity: each one doubles the wait before the next try (8 to 128
     * passes). Since the mesh currency fix the proof really reads blocks; on an RTX 4060 a herd in plain view cost 24%
     * FPS
     * trying every 8 passes. A thing that walks behind a wall is culled a little later; a skipped try only draws.
     */
    private static final it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap ENTITY_FAILS = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap();
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap BE_FAILS = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    /** The last winning search (axis or MIDDLE, plus 1 in the high half, layer in the low), tried first next time. */
    private static final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap BE_HINT = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();

    private static int backoff(int fails, int stagger) {
        int wait = SLAB_RETRY << Math.min(fails, 4); // 8, 16, 32, 64, 128
        return wait - stagger % SLAB_RETRY;
    }
    private static long frameSlabCulled;
    private static long frameBeTested;
    private static long frameBeCulled;
    private static long sumSlab;
    private static long sumBeTested;
    private static long sumBeCulled;
    private static double lastSlab;
    private static double lastBeTested;
    private static double lastBeCulled;
    // A renderer with either custom hook may use any distance. Keep its normal occlusion path.
    private static final ClassValue<Boolean> STANDARD_RANGE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("getViewDistance").getDeclaringClass() == BlockEntityRenderer.class
                        && type.getMethod("shouldRender", BlockEntity.class, Vec3.class).getDeclaringClass() == BlockEntityRenderer.class;
            } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
                return false;
            }
        }
    };

    private static boolean slabStage(EntityRenderDispatcher dispatcher, Entity e, AABB box) {
        int id = e.getId();
        int next = ENTITY_RETRY.getOrDefault(id, Integer.MIN_VALUE);
        if (next != Integer.MIN_VALUE && pass < next) {
            return false;
        }
        if (kind(dispatcher, e) == NEVER) {
            ENTITY_RETRY.put(id, pass + 64);
            return false;
        }
        if (!prove(box.inflate(0.5))) {
            int fails = ENTITY_FAILS.get(id);
            ENTITY_FAILS.put(id, fails + 1);
            ENTITY_RETRY.put(id, pass + backoff(fails, id & 7)); // staggered, backing off
            return false;
        }
        ENTITY_RETRY.remove(id);
        ENTITY_FAILS.remove(id);
        boolean culled = occluded(dispatcher, e);
        if (culled) {
            frameSlabCulled++;
        }
        return culled;
    }

    static boolean standardRange(Class<?> type) {
        return STANDARD_RANGE.get(type);
    }

    private static final int NEVER = 0;
    private static final int CULL = 1;
    private static final int TAG_ONLY = 2;

    /**
     * A proof says no sight line reaches the entity's box: cull it, or (oled.entities) draw only what shows beyond
     * its box (name tag, leash) when that is all that keeps it from being culled.
     */
    private static boolean occluded(EntityRenderDispatcher dispatcher, Entity e) {
        int k = kind(dispatcher, e);
        if (k == CULL) {
            frameCulled++;
            return true;
        }
        if (k == TAG_ONLY) {
            ee.vance.antimatter.oled.OledEntities.markTagOnly(e);
        }
        return false;
    }

    private static int kind(EntityRenderDispatcher dispatcher, Entity e) {
        if (eligible(dispatcher, e)) {
            return CULL;
        }
        return Feature.OLED_ENTITIES.on() && ee.vance.antimatter.oled.OledEntities.tagOnlyEligible(dispatcher, e) ? TAG_ONLY : NEVER;
    }

    private static boolean prove(AABB box) {
        if (box.hasNaN() || box.getXsize() > 32 || box.getYsize() > 32 || box.getZsize() > 32) {
            return false;
        }
        var mc = Minecraft.getInstance();
        if (mc.level == null) {
            return false;
        }
        var cam = mc.gameRenderer.getMainCamera().getPosition();
        PROOF.level = mc.level;
        PROOF.viewArea = viewArea;
        PROOF.stamp = stamp;
        PROOF.pass = mark;
        return PROOF.hidden(cam.x, cam.y, cam.z, box);
    }

    /** Block entities in drawn sections ({@code LevelRenderer} asks NeoForge's frustum test per block entity). */
    public static boolean blockEntityHidden(LevelRenderer lr, net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher dispatcher,
                                            net.minecraft.world.level.block.entity.BlockEntity be) {
        try {
            if (stampedPass != pass) {
                stamp(lr);
            }
            if (!usable) {
                return false;
            }
            frameBeTested++;
            if (Feature.OLED_ENTITIES.on() && ee.vance.antimatter.oled.OledEntities.sealedHiddenBlockEntity(dispatcher, be)) {
                frameBeCulled++;
                return true; // stage 0: sealed in, no open block touches the render box (the box NeoForge frustum-tests)
            }
            long key = be.getBlockPos().asLong();
            int next = BE_RETRY.getOrDefault(key, Integer.MIN_VALUE);
            if (next != Integer.MIN_VALUE && pass < next) {
                return false;
            }
            @SuppressWarnings("unchecked")
            var renderer = (BlockEntityRenderer<BlockEntity>) dispatcher.getRenderer(be);
            if (renderer == null || renderer.shouldRenderOffScreen(be)) {
                BE_RETRY.put(key, pass + 64);
                return false;
            }
            // Avoid proving a wall for something the dispatcher will normally reject for distance.
            // This only declines our test. The dispatcher still calls the real shouldRender.
            if (standardRange(renderer.getClass())
                    && !be.getBlockPos().closerToCenterThan(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(), 64.0)) {
                return false;
            }
            AABB rb = renderer.antimatter$getRenderBoundingBox(be);
            long hint = BE_HINT.get(key);
            PROOF.hintAxis = (int) (hint >>> 32) - 1;
            PROOF.hintLayer = (int) hint;
            boolean hidden = prove(rb);
            PROOF.hintAxis = -1;
            if (!hidden) {
                BE_HINT.remove(key);
                int fails = BE_FAILS.get(key);
                BE_FAILS.put(key, fails + 1);
                BE_RETRY.put(key, pass + backoff(fails, (int) (key & 7)));
                return false;
            }
            if (PROOF.wonAxis >= 0) {
                BE_HINT.put(key, ((long) (PROOF.wonAxis + 1) << 32) | (PROOF.wonLayer & 0xffffffffL));
            } else {
                BE_HINT.remove(key);
            }
            BE_RETRY.remove(key);
            BE_FAILS.remove(key);
            frameBeCulled++;
            return true;
        } catch (Throwable t) {
            Guard.fail(Feature.ENTITY_CULL, t);
            return false;
        }
    }

    private static boolean eligible(EntityRenderDispatcher dispatcher, Entity e) {
        if (e.noCulling || e instanceof Player || e instanceof FishingHook || e instanceof Display || e.hasCustomName()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (e == mc.getCameraEntity() || mc.shouldEntityAppearGlowing(e) || (mc.player != null && e.antimatter$hasCustomOutlineRendering(mc.player))) {
            return false;
        }
        if (e instanceof Leashable l && l.getLeashHolder() != null) {
            return false;
        }
        EntityRenderer<?> r = dispatcher.getRenderer(e);
        return r != null && PLAIN_RENDERER.get(r.getClass()) && !ee.vance.antimatter.oled.OledEntities.sideEffects(r.getClass());
    }

    /** The mark the last walk wrote into {@link #stamp}, and the list it walked (a still camera walks it once). */
    private static int mark;
    private static long markedList = Long.MIN_VALUE;
    private static ViewArea markedArea;

    private static void stamp(LevelRenderer lr) {
        stampedPass = pass;
        LevelRendererCullAccess acc = (LevelRendererCullAccess) lr;
        ObjectArrayList<SectionRenderDispatcher.RenderSection> vis = acc.antimatter$visibleSections();
        ViewArea va = acc.antimatter$viewArea();
        usable = terrainPass == pass && va != null && va.sections != null && vis != null && !vis.isEmpty();
        if (!usable) {
            return;
        }
        viewArea = (ViewAreaCullAccess) va;
        long list = ee.vance.antimatter.frame.VisibleSections.stamp(vis);
        if (list == markedList && va == markedArea && stamp.length >= va.sections.length) {
            return; // the same sections as the last walk: their stamps still read as this pass's
        }
        markedList = list;
        markedArea = va;
        if (stamp.length < va.sections.length) {
            stamp = new int[va.sections.length];
        }
        int[] st = stamp;
        int ps = ++mark;
        Object[] a = vis.elements();
        for (int i = 0, n = vis.size(); i < n; i++) {
            int idx = ((SectionRenderDispatcher.RenderSection) a[i]).index;
            if (idx >= 0 && idx < st.length) {
                st[idx] = ps;
            }
        }
    }

    /** One short F3 line. */
    public static String f3Short() {
        return ee.vance.antimatter.client.F3Facts.part(Math.round(lastCulled), Math.round(lastTested), "hidden");
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "entity occlusion %s: %.1f of %.1f tested entities skipped per frame (%.1f by a terrain layer proof), %.1f of %.1f block entities (last 240 frames), %d blocks read",
                Feature.ENTITY_CULL.on() ? "on" : "off", lastCulled, lastTested, lastSlab, lastBeCulled, lastBeTested, PROOF.blocksRead);
    }
}
