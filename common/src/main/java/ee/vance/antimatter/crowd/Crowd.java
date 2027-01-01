package ee.vance.antimatter.crowd;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.batch.Batcher;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.animtex.BufferSourceAnimAccess;
import ee.vance.antimatter.mixin.crowd.BlockDispatcherCrowdAccess;
import ee.vance.antimatter.mixin.crowd.DispatcherCrowdAccess;
import ee.vance.antimatter.mixin.model.BufferBuilderModelAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/**
 * Many entities on several cores ({@code render.crowd}, only when Antimatter is the only mod). Vanilla poses and writes
 * one entity after the other on the game thread and sends each to the graphics card in several draws. Here the entity
 * loop only collects the visible ones; a few threads pose and write them, each with renderers and models of its own
 * and into memory of its own, and the game thread then draws the results together.
 *
 * <p>Order. Inside one entity everything opaque keeps its place: the n-th run of each entity is drawn before any
 * entity's n+1-th, so clothes stay on top of the body they lie on. Runs of different entities change places only where
 * the depth test decides. Shadows on the ground come after everything opaque, then whatever blends, in vanilla's order.
 *
 * <p>Every renderer of the game was read for this: they share nothing but one scratch vector (see {@link #scratch}).
 * What does need the game thread (name tags, shield and trident models, player heads) is noticed while an entity is
 * drawn; that entity is thrown away and drawn again on the game thread. Other mods' renderers cannot be known like
 * this, which is why the feature belongs to the only-mod mode.
 */
public final class Crowd {
    private static final int FEWEST = 12, FEWEST_BLOCKS = 6, CHUNK = 3, MAX = 8192;

    static final class Job {
        Entity entity;
        /** Or a block entity, with the place it is drawn at. */
        BlockEntity block;
        final Matrix4f pose = new Matrix4f();
        final Matrix3f normal = new Matrix3f();
        double x, y, z;
        float yaw, partial;
        int light;
        /** What a shader pack knows it by (ShaderBridge.Host): only what has the same may be drawn together. */
        int tag;
        /** Who drew it (-1: nobody, the game thread must), and which of that recorder's runs are its own. */
        int by, from, to;
    }

    static final class Round {
        final AtomicInteger next = new AtomicInteger(), finished = new AtomicInteger();
        volatile int published;
        volatile boolean closed;
    }

    static volatile Round round;
    private static Job[] jobs = new Job[256];
    private static int count, lastCount, offered, lastBlocks, offeredBlocks;
    private static Round current;
    private static PoseStack.Pose base;

    private static Crew[] crew;
    private static Recorder own;
    private static final PoseStack OWN_POSES = new PoseStack();
    private static EntityRenderDispatcher main;
    private static MultiBufferSource.BufferSource source;
    private static final Map<EntityType<?>, Boolean> KNOWN = new IdentityHashMap<>();
    private static final Map<BlockEntityType<?>, Boolean> KNOWN_BLOCKS = new IdentityHashMap<>();
    private static volatile int generation;
    private static int builtFor = -1;
    private static int troubles;
    /** The shader add-on, while a pack draws this frame; null without one. */
    private static ShaderBridge.Host host;

    private static long frames;

    private Crowd() {
    }

    // ---------------------------------------------------------------- what other cores may not do

    /** On a crowd thread: marks the current entity for the game thread and returns true (the caller then does nothing). */
    public static boolean bail() {
        if (!(Thread.currentThread() instanceof Crew c)) return false;
        c.bailed = true;
        return true;
    }

    /** The game's one scratch vector for animations, per thread. */
    public static Vector3f scratch(Vector3f shared) {
        return Thread.currentThread() instanceof Crew c ? c.animation : shared;
    }

    public static boolean recording(MultiBufferSource buffers) {
        return buffers instanceof Recorder;
    }

    public static void recordItem(MultiBufferSource buffers, int item) {
        if (buffers instanceof Recorder r) r.itemBegins(item);
    }

    public static void recordItemEnd(MultiBufferSource buffers) {
        if (buffers instanceof Recorder r) r.itemEnds();
    }

    // ---------------------------------------------------------------- collecting (game thread)

    /** New renderers were made (start, resource reload): ours are out of date. */
    public static void reloaded(EntityRenderDispatcher d) {
        if (d == Minecraft.getInstance().getEntityRenderDispatcher() || main == null || d == main) generation++;
    }

    /** From the entity loop. True: this entity is drawn at {@link #finish}. */
    public static boolean take(EntityRenderDispatcher dispatcher, Entity e, double x, double y, double z, float yaw, float partial, PoseStack poses,
                               MultiBufferSource buffers, int light) {
        offered++;
        if (!Feature.CROWD.on() || count >= MAX) return false;
        if (count == 0 && (lastCount < FEWEST || !begin(dispatcher, buffers))) return false;
        if (buffers != source || dispatcher != main || !known(e, dispatcher)) return false;
        Job j = job();
        j.entity = e;
        j.x = x;
        j.y = y;
        j.z = z;
        j.yaw = yaw;
        j.partial = partial;
        j.light = light;
        j.tag = host == null ? 0 : host.entityTag(e);
        if (count == 0) base = poses.last();
        added();
        return true;
    }

    private static Job job() {
        if (count == jobs.length) jobs = Arrays.copyOf(jobs, count * 2);
        Job j = jobs[count];
        if (j == null) j = jobs[count] = new Job();
        j.by = -1;
        return j;
    }

    private static void added() {
        count++;
        if (count >= 6 && count % CHUNK == 0) publish();
    }

    /** From the block entity loops, for whatever {@code Replay} does not hold ready. True: drawn at {@link #finishBlocks}. */
    public static boolean takeBlock(BlockEntityRenderDispatcher dispatcher, BlockEntity e, float partial, PoseStack poses, MultiBufferSource buffers) {
        offeredBlocks++;
        if (!Feature.CROWD.on() || count >= MAX) return false;
        if (count == 0) {
            Minecraft mc = Minecraft.getInstance();
            if (lastBlocks < FEWEST_BLOCKS || !begin(mc.getEntityRenderDispatcher(), buffers) || dispatcher != mc.getBlockEntityRenderDispatcher()) return false;
        }
        if (buffers != source || !knownBlock(e, dispatcher)) return false;
        Job j = job();
        j.block = e;
        j.partial = partial;
        j.pose.set(poses.last().pose());
        j.normal.set(poses.last().normal());
        j.tag = host == null ? 0 : host.blockEntityTag(e);
        if (count == 0) base = poses.last();
        added();
        return true;
    }

    private static boolean knownBlock(BlockEntity e, BlockEntityRenderDispatcher dispatcher) {
        Boolean k = KNOWN_BLOCKS.get(e.getType());
        if (k == null) {
            BlockEntityRenderer<?> r = dispatcher.getRenderer(e);
            // Signs are mostly text, and text belongs to the game thread.
            k = r != null && r.getClass().getName().startsWith("net.minecraft.") && !(r instanceof SignRenderer) && !(r instanceof StructureBlockRenderer);
            KNOWN_BLOCKS.put(e.getType(), k);
        }
        return k;
    }

    /** Right after both block entity loops, before vanilla draws the sheets most of them use. */
    public static void finishBlocks() {
        finish();
    }

    private static boolean begin(EntityRenderDispatcher dispatcher, MultiBufferSource buffers) {
        Minecraft mc = Minecraft.getInstance();
        if (!(buffers instanceof MultiBufferSource.BufferSource b) || b != mc.renderBuffers().bufferSource() || dispatcher != mc.getEntityRenderDispatcher()
                || dispatcher.shouldRenderHitBoxes() || !RenderSystem.isOnRenderThread()) return false;
        host = ShaderBridge.packActive() ? ShaderBridge.host() : null;
        if (host != null && !host.crowds()) return false;
        source = b;
        main = dispatcher;
        return crewReady(mc);
    }

    /** Every frame before the first entity. */
    public static void frame() {
        lastCount = offered;
        offered = 0;
        lastBlocks = offeredBlocks;
        offeredBlocks = 0;
        if (count != 0) drop();
        if ((frames & 1023) == 1023) {
            for (var m : STORES) tidy(m);
            tidy(SHADOWS);
        }
    }

    private static boolean known(Entity e, EntityRenderDispatcher dispatcher) {
        Boolean k = KNOWN.get(e.getType());
        if (k == null) {
            EntityRenderer<?> r = dispatcher.getRenderer(e);
            // Players bring skins and capes from the network, frames bring maps, displays bring text: rare, and at home on the game thread.
            k = r != null && r.getClass().getName().startsWith("net.minecraft.") && !(r instanceof PlayerRenderer) && !(r instanceof ItemFrameRenderer)
                    && !(r instanceof DisplayRenderer<?, ?>) && !(r instanceof FishingHookRenderer) && !(r instanceof PaintingRenderer);
            KNOWN.put(e.getType(), k);
        }
        return k;
    }

    private static boolean crewReady(Minecraft mc) {
        if (builtFor != generation) {
            // Made on the crew's own threads: baking all models takes a few milliseconds, the game goes on without us meanwhile.
            builtFor = generation;
            KNOWN.clear();
            KNOWN_BLOCKS.clear();
            if (crew == null) {
                var fixed = ((BufferSourceAnimAccess) source).antimatter$aFixed().keySet();
                own = new Recorder(fixed);
                Crew[] c = new Crew[ee.vance.antimatter.plain.Old.clamp(Runtime.getRuntime().availableProcessors() / 4, 1, 4)];
                for (int i = c.length - 1; i >= 0; i--) {
                    c[i] = new Crew(i + 1, new Recorder(fixed));
                    if (i + 1 < c.length) c[i].next = c[i + 1];
                }
                crew = c;
                for (Crew w : c) w.start();
                Log.info("Crowd: " + c.length + " more cores draw entities");
            }
            int g = generation;
            for (Crew w : crew) {
                w.dispatcher = null;
                net.minecraft.Util.backgroundExecutor().execute(() -> {
                    try {
                        DispatcherCrowdAccess a = (DispatcherCrowdAccess) main;
                        EntityRenderDispatcher d = new EntityRenderDispatcher(mc, main.textureManager, a.antimatter$items(), a.antimatter$blocks(), a.antimatter$font(), main.options, a.antimatter$models());
                        ((DispatcherCrowdAccess) d).antimatter$renderers(EntityRenderers.createEntityRenderers(new EntityRendererProvider.Context(d, a.antimatter$items(), a.antimatter$blocks(), d.getItemInHandRenderer(), mc.getResourceManager(), a.antimatter$models(), a.antimatter$font())));
                        BlockEntityRenderDispatcher b = new BlockEntityRenderDispatcher(a.antimatter$font(), a.antimatter$models(), a::antimatter$blocks, a::antimatter$items, () -> d);
                        ((BlockDispatcherCrowdAccess) b).antimatter$renderers(BlockEntityRenderers.createEntityRenderers(new BlockEntityRendererProvider.Context(b, a.antimatter$blocks(), a.antimatter$items(), d, a.antimatter$models(), a.antimatter$font())));
                        if (g == generation) {
                            w.blocks = b;
                            w.dispatcher = d;
                        }
                    } catch (Throwable t) {
                        Guard.fail(Feature.CROWD, t);
                    }
                });
            }
            return false;
        }
        for (Crew w : crew) if (w.dispatcher == null) return false;
        return true;
    }

    private static void publish() {
        Round r = current;
        if (r == null) {
            Minecraft mc = Minecraft.getInstance();
            for (Crew w : crew) {
                ready(w.dispatcher, w.poses);
                w.blocks.prepare(mc.level, main.camera, mc.hitResult);
            }
            ready(null, OWN_POSES);
            r = current = new Round();
            r.published = count;
            round = r;
            if (crew[0].parked) LockSupport.unpark(crew[0]);
        } else {
            r.published = count;
        }
    }

    private static void ready(EntityRenderDispatcher d, PoseStack poses) {
        poses.last().pose().set(base.pose());
        poses.last().normal().set(base.normal());
        if (d == null) return;
        DispatcherCrowdAccess a = (DispatcherCrowdAccess) main;
        d.prepare(a.antimatter$level(), main.camera, main.crosshairPickEntity);
        d.setRenderShadow(a.antimatter$shadows());
    }

    // ---------------------------------------------------------------- the work (every core)

    static void work(Round r, int who, EntityRenderDispatcher d, Recorder rec, PoseStack poses, Crew self) {
        while (true) {
            int i = r.next.get(), p = r.published;
            if (i >= p) {
                if (r.closed && r.next.get() >= r.published) return;
                Thread.onSpinWait();
                continue;
            }
            int end = Math.min(p, i + CHUNK);
            if (!r.next.compareAndSet(i, end)) continue;
            for (int k = i; k < end; k++) one(jobs[k], who, d, rec, poses, self);
            r.finished.addAndGet(end - i);
        }
    }

    private static void one(Job j, int who, EntityRenderDispatcher d, Recorder rec, PoseStack poses, Crew self) {
        int from = rec.runs;
        boolean fine = false;
        if (self != null) self.bailed = false;
        try {
            if (j.block != null) block(j, self == null ? Minecraft.getInstance().getBlockEntityRenderDispatcher() : self.blocks, poses, rec);
            else d.render(j.entity, j.x, j.y, j.z, j.yaw, j.partial, poses, rec, j.light);
            if (self == null || !self.bailed) {
                rec.endEntity();
                fine = true;
            }
        } catch (Throwable t) {
            if (self == null) throw t;
            trouble(j.block != null ? j.block.getType() : j.entity.getType(), t);
        } finally {
            if (!fine) {
                rec.rollBack(from);
                while (!poses.clear()) poses.popPose();
            }
        }
        if (fine) {
            j.from = from;
            j.to = rec.runs;
            j.by = who;
        }
    }

    /** What {@code BlockEntityRenderDispatcher.setupAndRender} does. */
    private static void block(Job j, BlockEntityRenderDispatcher d, PoseStack poses, Recorder rec) {
        BlockEntityRenderer<BlockEntity> r = d.getRenderer(j.block);
        poses.pushPose();
        poses.last().pose().set(j.pose);
        poses.last().normal().set(j.normal);
        var level = j.block.getLevel();
        r.render(j.block, j.partial, poses, rec, level == null ? 15728880 : LevelRenderer.getLightColor(level, j.block.getBlockPos()), OverlayTexture.NO_OVERLAY);
        poses.popPose();
    }

    private static synchronized void trouble(Object type, Throwable t) {
        if (++troubles <= 3) Log.warn("Crowd: " + type + " goes back to the game thread: " + (t.getCause() == null ? t : t.getCause()));
        if (troubles == 3) Guard.fail(Feature.CROWD, t);
    }

    // ---------------------------------------------------------------- drawing (game thread)

    /** Right after the entity loop. */
    public static void finish() {
        if (count == 0) return;
        try {
            if (current == null) publish();
            Round r = current;
            r.published = count;
            r.closed = true;
            work(r, 0, main, own, OWN_POSES, null);
            if (r.finished.get() < count) {
                while (r.finished.get() < count) Thread.onSpinWait();
            }
            for (int i = 0; i < count; i++) {
                Job j = jobs[i];
                if (j.by < 0) {
                    one(j, 0, main, own, OWN_POSES, null);
                }
            }
            draw();
            frames++;
        } catch (net.minecraft.ReportedException e) {
            throw e; // what vanilla does with a broken entity
        } catch (Throwable t) {
            Guard.fail(Feature.CROWD, t);
        } finally {
            drop();
        }
    }

    private static void drop() {
        Round r = current;
        if (r != null) {
            r.closed = true;
            // nobody may still write when the memory is reset
            int left = r.next.getAndSet(Integer.MAX_VALUE / 2), claimed = Math.min(left, r.published);
            while (r.finished.get() < claimed) Thread.onSpinWait();
        }
        current = null;
        for (int i = 0; i < count; i++) {
            jobs[i].entity = null;
            jobs[i].block = null;
        }
        count = 0;
        base = null;
        host = null;
        if (own != null) own.reset();
        if (crew != null) for (Crew w : crew) w.recorder.reset();
    }

    private static final class Together {
        final RenderType type;
        final int tag, item;
        /** Another tag or item of the same type. */
        Together next;
        final ByteBufferBuilder bytes = new ByteBufferBuilder(16384);
        int vertices;
        long used;

        Together(RenderType type, int tag, int item) {
            this.type = type;
            this.tag = tag;
            this.item = item;
        }

        void add(MeshData m) {
            ByteBuffer b = m.vertexBuffer();
            int n = b.remaining();
            MemoryUtil.memCopy(MemoryUtil.memAddress(b), bytes.reserve(n), n);
            vertices += m.drawState().vertexCount();
        }

        void free() {
            bytes.close();
        }

        void draw() {
            int n = vertices;
            vertices = 0;
            ByteBufferBuilder.Result r = bytes.build();
            if (r == null) return;
            VertexFormat.Mode mode = type.mode();
            MeshData mesh = new MeshData(r, new MeshData.DrawState(type.format(), n, mode.indexCount(n), mode, VertexFormat.IndexType.least(n)));
            Crowd.draw(type, mesh, tag, item);
        }
    }

    private static void draw(RenderType type, MeshData mesh, int tag, int item) {
        if (host == null) {
            type.draw(mesh);
            return;
        }
        boolean wanted = host.beginTagged(tag, item, type);
        try {
            if (wanted) type.draw(mesh);
            else mesh.close();
        } finally {
            host.endTagged();
        }
    }

    /** By place inside the entity, then by type (and, for a shader pack, by tag and item). */
    private static final List<Map<RenderType, Together>> STORES = new ArrayList<>();
    private static final List<List<Together>> LISTED = new ArrayList<>();
    private static final Map<RenderType, Together> SHADOWS = new IdentityHashMap<>();
    private static final List<Together> SHADOWS_LISTED = new ArrayList<>();
    private static int[] lateTags = new int[256], lateItems = new int[256];
    private static RenderType[] lateTypes = new RenderType[256];
    private static MeshData[] lateMeshes = new MeshData[256];
    private static ByteBufferBuilder sorting;

    private static void draw() {
        int late = 0;
        RenderType shadow = DispatcherCrowdAccess.antimatter$shadowType();
        for (int i = 0; i < count; i++) {
            Job j = jobs[i];
            Recorder rec = j.by == 0 ? own : crew[j.by - 1].recorder;
            boolean ordered = false;
            int place = 0;
            for (int k = j.from; k < j.to; k++) {
                RenderType t = rec.types[k];
                MeshData m = rec.meshes[k];
                if (rec.isFixed[k]) {
                    append(t, m, j.tag, rec.items[k]);
                } else if (t == shadow && !ordered) {
                    store(SHADOWS, SHADOWS_LISTED, t, j.tag, 0).add(m);
                } else if (!ordered && Batcher.orderFree(t)) {
                    store(place++, t, j.tag, host == null ? 0 : rec.items[k]).add(m);
                } else {
                    ordered = true;
                    if (late == lateTypes.length) {
                        lateTypes = Arrays.copyOf(lateTypes, late * 2);
                        lateMeshes = Arrays.copyOf(lateMeshes, late * 2);
                        lateTags = Arrays.copyOf(lateTags, late * 2);
                        lateItems = Arrays.copyOf(lateItems, late * 2);
                    }
                    lateTypes[late] = t;
                    lateTags[late] = j.tag;
                    lateItems[late] = rec.items[k];
                    lateMeshes[late++] = m;
                    rec.meshes[k] = null; // drawing it gives its memory back
                }
            }
            if (ordered) {
                flushRuns(late);
                late = 0;
            }
        }
        flushRuns(late);
    }

    private static void flushRuns(int late) {
        for (List<Together> l : LISTED) {
            for (Together s : l) s.draw();
            l.clear();
        }
        for (Together s : SHADOWS_LISTED) s.draw();
        SHADOWS_LISTED.clear();
        for (int i = 0; i < late; i++) {
            RenderType t = lateTypes[i];
            MeshData m = lateMeshes[i];
            lateTypes[i] = null;
            lateMeshes[i] = null;
            if (t.sortOnUpload()) {
                if (sorting == null) sorting = new ByteBufferBuilder(65536);
                m.sortForUpload(sorting, RenderSystem.getVertexSorting());
            }
            draw(t, m, lateTags[i], lateItems[i]);
        }
    }

    private static Together store(int place, RenderType t, int tag, int item) {
        while (STORES.size() <= place) {
            STORES.add(new IdentityHashMap<>());
            LISTED.add(new ArrayList<>());
        }
        return store(STORES.get(place), LISTED.get(place), t, tag, item);
    }

    private static Together store(Map<RenderType, Together> of, List<Together> listed, RenderType t, int tag, int item) {
        Together first = of.get(t), s = first;
        while (s != null && (s.tag != tag || s.item != item)) s = s.next;
        if (s == null) {
            s = new Together(t, tag, item);
            s.next = first;
            of.put(t, s);
        }
        if (s.vertices == 0) listed.add(s);
        s.used = frames;
        return s;
    }

    /** Memory of what was not drawn for a while goes back. */
    private static void tidy(Map<RenderType, Together> of) {
        of.replaceAll((t, first) -> {
            Together kept = null;
            for (Together s = first, next; s != null; s = next) {
                next = s.next;
                if (s.vertices == 0 && frames - s.used > 1000) {
                    s.free();
                } else {
                    s.next = kept;
                    kept = s;
                }
            }
            return kept;
        });
    }

    /** Glint and the other types vanilla draws at a fixed moment later: into vanilla's own buffer for them. */
    private static void append(RenderType t, MeshData m, int tag, int item) {
        BufferBuilder to;
        if (host == null) {
            to = (BufferBuilder) source.getBuffer(t);
        } else {
            host.beginTagged(tag, item, null);
            to = (BufferBuilder) source.getBuffer(t);
            host.endTagged();
        }
        BufferBuilderModelAccess a = (BufferBuilderModelAccess) to;
        ByteBuffer b = m.vertexBuffer();
        int n = b.remaining(), v = m.drawState().vertexCount();
        long at = a.antimatter$mBuffer().reserve(n);
        MemoryUtil.memCopy(MemoryUtil.memAddress(b), at, n);
        a.antimatter$mSetVertices(a.antimatter$mVertices() + v);
        a.antimatter$mSetVertexPointer(at + n - t.format().getVertexSize());
    }
}
