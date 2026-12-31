package ee.vance.antimatter.modern;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.lane.Lane;
import ee.vance.antimatter.mixin.model.BufferBuilderModelAccess;
import ee.vance.antimatter.platform.Door;
import ee.vance.antimatter.platform.Others;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.entity.ClientAvatarEntity;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.blockentity.AbstractSignRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.BlockEntityWithBoundingBoxRenderer;
import net.minecraft.client.renderer.blockentity.SpawnerRenderer;
import net.minecraft.client.renderer.blockentity.TrialSpawnerRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.FishingHookRenderer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.FeatureRenderer;
import net.minecraft.client.renderer.feature.FeatureRendererType;
import net.minecraft.client.renderer.feature.submit.BatchableSubmit;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.feature.submit.TranslucentSubmit;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.Camera;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.block.AbstractSkullBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

/**
 * Many entities on several cores ({@code render.crowd}; next to other mods {@link Company} says which ones). The game reads
 * all entities, notes down what to draw and then works out every vertex, one after the other on one core. Here the
 * loop over the entities only collects the visible ones. A few more cores read, pose and write them at once, each with
 * renderers and models of its own ({@link Hand}), while the game thread goes on with the rest of the frame; when the
 * drawing starts, everything is put together in the order the entities came in and sent with one draw per material.
 */
public final class Crowd {
    static final int CHUNK = 3;
    private static final int FEWEST = 10, MAX = 1 << 16;

    /** What the crowd knows about one kind of entity or block entity. Game thread only. */
    static final class Kind {
        final Object type;
        boolean crew;
        int jobs, back;

        Kind(Object type, boolean crew) {
            this.type = type;
            this.crew = crew;
        }
    }

    static final class Job {
        Entity entity;
        BlockEntity block;
        Kind kind;
        float partial;
        /** The game's question whether it is in view was already answered with yes. */
        boolean visible;
        /** Why it goes back to the game: a {@link Company.HandBack} or a real exception. */
        Throwable trouble;
        String why;
        boolean once;
        /** Who did it (-1: nobody, the game thread must), and which of that hand's calls are its own. */
        int by, from, to;
    }

    /**
     * Nobody spins longer than this (ns): a core that waits for work may be the one the game thread needs to go on, and then
     * it stands still for whole time slices, 4 ms on Linux and 15 on Windows.
     */
    static long spin = 20_000L; // not final: compared while the game runs
    /** So much is handed out at once while the game thread still collects: less is not worth waking anybody. */
    static int load = 48;

    /** Something of this round is left to begin (while it is open: a whole group). */
    private static boolean waiting(Round r) {
        return r != null && left(r) >= (r.closed ? 1 : CHUNK);
    }

    private static int left(Round r) {
        return (r.copies ? r.all : r.published) - r.next.get();
    }

    /** One wave of work: jobs until {@code closed}, or copies of finished vertices to the graphics card's memory. */
    static final class Round {
        final AtomicInteger next = new AtomicInteger();
        final Count finished = new Count();
        final boolean copies;
        /** Copies: how many there are. Kept here, because somebody may look at this round when the next one is being made. */
        final int all;
        volatile int published;
        volatile boolean closed;

        Round(boolean copies, int all) {
            this.copies = copies;
            this.all = all;
            this.closed = copies;
        }
    }

    static volatile Round round;
    private static Round current;
    private static Job[] jobs = new Job[256];
    private static int count, offered, lastOffered;
    private static CameraRenderState camera;
    private static double camX, camY, camZ;
    private static LevelRenderState state;
    private static LevelExtractor extractor;
    private static Entity viewer;
    private static Frustum view;
    private static long fade;
    private static final AtomicInteger seen = new AtomicInteger();
    /** How many of them were in the picture, one frame late: F3 asks before the crowd is done. */
    private static int drawn;

    private static Crew[] crew;
    /** The game thread's hand. It has renderers of its own as well: the game's are for what stays with the game. */
    private static volatile Hand own;
    private static EntityRenderDispatcher games;
    /** Everything taken this frame is read and written. */
    private static boolean complete;
    private static volatile int generation;
    private static int builtFor = -1, troubles;
    private static final Map<EntityType<?>, Kind> KNOWN = new IdentityHashMap<>();
    private static final Map<BlockEntityType<?>, Kind> KNOWN_BLOCKS = new IdentityHashMap<>();
    /** Kinds whose renderers only consist of the game's own code (all of them without other mods). */
    private static volatile Plain plain;
    private static int heard, looks;
    private static final ThreadLocal<Hand[]> BUILDING = new ThreadLocal<>();

    private static long frames, taken, again, callsMade, draws, waitNs, bytes;

    private Crowd() {
    }

    // ---------------------------------------------------------------- the crew

    static final class Crew extends Door.Elsewhere {
        final int index;
        volatile Hand hand;
        volatile boolean parked;
        /** New renderers to make, before the next round. */
        volatile Runnable build;
        Crew next;
        final Company.HandBack back = new Company.HandBack();
        final Map<Object, Boolean> models = new IdentityHashMap<>();
        final Relay.Worker relay = new Relay.Worker(false);
        private Relay.Round relayed;

        Crew(int index) {
            super("Antimatter Crowd " + index);
            this.index = index;
            setDaemon(true);
        }

        @Override
        public void run() {
            Round last = null;
            long idleSince = System.nanoTime();
            while (true) {
                Runnable b = build;
                if (b != null) {
                    build = null;
                    b.run();
                }
                Relay.Round q = Relay.round;
                if (q != relayed && q != null) {
                    if (next != null && next.parked && q.left() > 0) LockSupport.unpark(next);
                    try {
                        Relay.work(q, relay);
                    } catch (Throwable t) {
                        Log.warn("Crowd worker: " + t);
                    }
                    relayed = q;
                    idleSince = System.nanoTime();
                    continue;
                }
                Round r = round;
                if (r == last || hand == null || !waiting(r)) {
                    if (System.nanoTime() - idleSince < spin) {
                        Thread.onSpinWait();
                        continue;
                    }
                    parked = true;
                    if (round == r && (r == last || !waiting(r)) && Relay.round == q) LockSupport.parkNanos(this, 100_000_000L);
                    parked = false;
                    continue;
                }
                if (next != null && next.parked && left(r) > (r.copies ? 1 : CHUNK * 2)) LockSupport.unpark(next); // enough for one more
                try {
                    if (r.copies) copy(r);
                    else work(r, hand);
                    if (r.closed) last = r;
                } catch (Throwable t) {
                    Log.warn("Crowd worker: " + t);
                    last = r;
                }
                idleSince = System.nanoTime();
            }
        }
    }

    /** The hand a model made right now belongs to (null: the game's own). */
    public static Object owner() {
        Hand[] h = BUILDING.get();
        if (h != null) return h; // replaced by the hand itself once it exists
        return Thread.currentThread() instanceof Crew c ? c.hand : null;
    }

    /** New renderers were made (start, resource packs): ours are out of date. */
    public static void reloaded(EntityRenderDispatcher d) {
        if (games != null && d != games) return;
        generation++;
        Relay.reloaded();
    }

    /** The other cores, once. */
    static synchronized void hire() {
        if (crew == null) {
            Crew[] c = new Crew[Math.clamp(Runtime.getRuntime().availableProcessors() / 4, 1, 5)];
            for (int i = c.length - 1; i >= 0; i--) {
                c[i] = new Crew(i + 1);
                if (i + 1 < c.length) c[i].next = c[i + 1];
            }
            crew = c;
            for (Crew w : c) w.start();
            Log.info("Crowd: " + c.length + " more cores draw entities");
        }
    }

    private static boolean crewReady(Minecraft mc) {
        if (builtFor != generation) {
            builtFor = generation;
            KNOWN.clear();
            KNOWN_BLOCKS.clear();
            games = mc.getEntityRenderDispatcher();
            hire();
            Company.look();
            Company.forget();
            heard = Others.listeners();
            plain = null;
            int g = generation;
            Hand before = own; // nobody works here: this is asked before the first entity of a frame
            own = null;
            if (before != null) before.close();
            for (Crew w : crew) {
                Hand old = w.hand;
                w.hand = null;
                if (old != null) old.close();
                w.build = () -> {
                    w.models.clear();
                    try {
                        Plain p = plain(mc, g);
                        if (w == crew[0]) {
                            Hand h = build(mc, 0, p);
                            if (g == generation) own = h;
                        }
                        Hand h = build(mc, w.index, p);
                        if (g == generation) w.hand = h;
                    } catch (Throwable t) {
                        Company.HandBack back = Company.handedBack(t);
                        if (back == null) Guard.fail(Feature.CROWD, t);
                        else Guard.disable(Feature.CROWD, back.why + " changes how the renderers are made");
                    }
                };
                LockSupport.unpark(w);
            }
            return false;
        }
        if (own == null) return false;
        for (Crew w : crew) if (w.hand == null) return false;
        return true;
    }

    /** The kinds whose renderers other cores may have copies of, for one set of renderers. */
    static final class Plain {
        int generation;
        final java.util.Set<EntityType<?>> entities = java.util.concurrent.ConcurrentHashMap.newKeySet();
        final java.util.Set<BlockEntityType<?>> blocks = java.util.concurrent.ConcurrentHashMap.newKeySet();
    }

    private static final Object LOOK = new Object();

    /** The first core looks through the game's renderers, the others wait for what it finds. */
    private static Plain plain(Minecraft mc, int g) {
        synchronized (LOOK) {
            Plain p = plain;
            if (p != null && p.generation == g) return p;
            long t = System.nanoTime();
            p = new Plain();
            p.generation = g;
            EntityRenderDispatcher m = mc.getEntityRenderDispatcher();
            BlockEntityRenderDispatcher b = mc.getBlockEntityRenderDispatcher();
            for (var e : m.renderers.entrySet()) {
                String who = guest(provider(e.getKey()), e.getValue());
                if (who == null) p.entities.add(e.getKey());
                else Company.stays(id(e.getKey()), who);
            }
            for (EntityType<?> players : new EntityType<?>[]{EntityTypes.PLAYER, EntityTypes.MANNEQUIN}) {
                String who = null;
                for (Object r : (players == EntityTypes.PLAYER ? m.playerRenderers : m.mannequinRenderers).values()) who = who == null ? guest(players, r) : who;
                if (who == null) p.entities.add(players);
                else Company.stays(id(players), who);
            }
            for (var e : b.renderers.entrySet()) {
                String who = guest(provider(e.getKey()), e.getValue());
                if (who == null) p.blocks.add(e.getKey());
                else Company.stays(id(e.getKey()), who);
            }
            if (Company.GUESTS) Log.info("Crowd: looked through " + (m.renderers.size() + b.renderers.size()) + " renderers in " + (System.nanoTime() - t) / 1_000_000 + " ms");
            return plain = p;
        }
    }

    private static String guest(Object provider, Object renderer) {
        if (!Company.GUESTS) return null;
        if (provider == null) return "no way to make another renderer";
        if (!Company.known(provider.getClass())) return "a renderer of " + Company.owner(provider.getClass().getName());
        String c = Company.guest(renderer);
        return c == null ? null : "with " + Company.owner(c);
    }

    static String id(Object type) {
        return String.valueOf(type instanceof EntityType<?> e ? EntityType.getKey(e) : BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey((BlockEntityType<?>) type));
    }

    private static EntityRendererProvider<?> provider(EntityType<?> t) {
        return BuiltInClientRegistries.ENTITY_RENDERER.getValue(net.minecraft.resources.ResourceKey.create(ClientRegistries.ENTITY_RENDERER, EntityType.getKey(t)));
    }

    private static BlockEntityRendererProvider<?, ?> provider(BlockEntityType<?> t) {
        return BuiltInClientRegistries.BLOCK_ENTITY_RENDERER.getValue(net.minecraft.resources.ResourceKey.create(ClientRegistries.BLOCK_ENTITY_RENDERER, BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(t)));
    }

    /** Renderers and models of its own for one core. Only the plain kinds, one by one: no event of a loader runs for them. */
    private static Hand build(Minecraft mc, int index, Plain plain) {
        EntityRenderDispatcher m = mc.getEntityRenderDispatcher();
        BlockEntityRenderDispatcher b = mc.getBlockEntityRenderDispatcher();
        BUILDING.set(new Hand[1]);
        try {
            EntityRenderDispatcher e = new EntityRenderDispatcher(m.textureManager, m.blockModelResolver, m.itemModelResolver, m.mapRenderer, m.atlasManager, m.font, m.options, m.entityModels, m.equipmentAssets, m.playerSkinRenderCache, m.palettedTextures);
            EntityRendererProvider.Context c = new EntityRendererProvider.Context(e, m.blockModelResolver, m.itemModelResolver, m.mapRenderer, mc.getResourceManager(), m.entityModels.get(), m.equipmentAssets, m.atlasManager, m.font, m.playerSkinRenderCache, m.palettedTextures);
            Map<EntityType<?>, EntityRenderer<?, ?>> mine = new IdentityHashMap<>();
            for (var x : m.renderers.entrySet()) {
                EntityType<?> t = x.getKey();
                if (plain.entities.contains(t)) make(t, plain.entities, () -> provider(t).create(c), x.getValue(), r -> mine.put(t, r));
            }
            e.renderers = mine;
            if (plain.entities.contains(EntityTypes.PLAYER)) make(EntityTypes.PLAYER, plain.entities, () -> avatars(m.playerRenderers, c), null, r -> e.playerRenderers = r);
            if (plain.entities.contains(EntityTypes.MANNEQUIN)) make(EntityTypes.MANNEQUIN, plain.entities, () -> avatars(m.mannequinRenderers, c), null, r -> e.mannequinRenderers = r);
            BlockEntityRenderDispatcher k = new BlockEntityRenderDispatcher(b.font, b.entityModelSet, b.blockModelResolver, b.itemModelResolver, e, b.sprites, b.playerSkinRenderCache);
            BlockEntityRendererProvider.Context d = new BlockEntityRendererProvider.Context(k, b.blockModelResolver, b.itemModelResolver, e, b.entityModelSet.get(), b.font, b.sprites, b.playerSkinRenderCache);
            Map<BlockEntityType<?>, BlockEntityRenderer<?, ?>> blocks = new IdentityHashMap<>();
            for (var x : b.renderers.entrySet()) {
                BlockEntityType<?> t = x.getKey();
                if (plain.blocks.contains(t)) make(t, plain.blocks, () -> provider(t).create(d), x.getValue(), r -> blocks.put(t, r));
            }
            k.renderers = blocks;
            return BUILDING.get()[0] = new Hand(index, e, k);
        } finally {
            BUILDING.remove();
        }
    }

    private static <T extends Avatar & ClientAvatarEntity> Map<PlayerModelType, AvatarRenderer<T>> avatars(Map<PlayerModelType, AvatarRenderer<T>> game, EntityRendererProvider.Context c) {
        Map<PlayerModelType, AvatarRenderer<T>> out = new java.util.EnumMap<>(PlayerModelType.class);
        for (PlayerModelType t : game.keySet()) {
            AvatarRenderer<T> r = new AvatarRenderer<>(c, t == PlayerModelType.SLIM);
            if (!Company.same(r, game.get(t))) throw new IllegalStateException("other layers");
            out.put(t, r);
        }
        return out;
    }

    /** One renderer of our own. When it cannot be made, or comes out another way than the game's, its kind stays with the game. */
    private static <R> void make(Object type, java.util.Set<?> kinds, java.util.function.Supplier<R> maker, Object game, Consumer<R> out) {
        try {
            R r = maker.get();
            if (game == null || Company.same(r, game)) {
                out.accept(r);
                return;
            }
            if (kinds.remove(type)) Company.stays(id(type), "layers were added to it");
        } catch (Throwable t) {
            Company.HandBack h = Company.handedBack(t);
            if (!kinds.remove(type)) return;
            Company.stays(id(type), h != null ? "patched by " + Company.owner(h.why) : "no second renderer");
            if (h == null) Log.warn("Crowd: no second renderer for " + id(type) + ": " + t);
        }
    }

    /** Something only the game thread can make (a texture): on another core the entity goes back, and that does not count against its kind. */
    public static final class GameThreadOnly {
        public static void check() {
            home();
        }
    }

    /** Called where something is made that only the game thread can make. */
    public static void home() {
        if (Thread.currentThread() instanceof Crew c) throw c.back.once();
    }

    /** Whether this hand alone may pose the model. */
    static boolean owns(Hand h, Object owner) {
        return owner == h || owner instanceof Hand[] b && b[0] == h;
    }

    // ---------------------------------------------------------------- collecting (game thread)

    /** Every frame before the first entity. */
    public static void frame(LevelRenderState level, LevelExtractor reader, Camera eye, Frustum frustum) {
        CameraRenderState c = level.cameraRenderState;
        state = level;
        extractor = reader;
        viewer = eye.entity();
        view = frustum;
        lastOffered = offered;
        offered = 0;
        // The picture before is written by now (Lane.FEATURES); only copies of it may still be on their way.
        Round c0 = copies;
        if (c0 != null) {
            copy(c0);
            wait(c0, c0.all);
        }
        if (count != 0) drop();
        if (c0 != null && !Lane.split()) copied();
        clear();
        camera = c;
        camX = c.pos.x;
        camY = c.pos.y;
        camZ = c.pos.z;
        if (Company.GUESTS && plain != null && (++looks & 63) == 0) {
            int now = Others.listeners();
            if (now != heard) { // somebody began or stopped to listen
                heard = now;
                KNOWN.clear();
                KNOWN_BLOCKS.clear();
            }
        }
        if (Company.GUESTS && plain != null && (looks & 15) == 0) Company.say(kinds());
    }

    private static int kinds() {
        Plain p = plain;
        if (p == null) return 0;
        int n = p.entities.size() + p.blocks.size();
        for (Map<?, Kind> m : List.of(KNOWN, KNOWN_BLOCKS)) for (var e : m.entrySet()) if (!e.getValue().crew && (p.entities.contains(e.getKey()) || p.blocks.contains(e.getKey()))) n--;
        return n;
    }

    /** The game thread has to ask whether an entity is in view before it offers it, because another mod has a say in that. */
    public static boolean askFirst() {
        return Company.askFirst;
    }

    /** True: this entity is looked at, read and drawn by the crowd (or is out of view), the game does nothing more with it. */
    public static boolean take(Entity e, float partial, long fadeDuration, boolean visible) {
        offered++;
        // The player's own body is the game's: it draws it only while the camera sits in it.
        if (e == viewer || e instanceof LocalPlayer || !ready() || Company.entities != null) return false;
        fade = fadeDuration;
        Kind k = known(e, partial, visible);
        if (!k.crew) return false;
        Job j = job(k, partial);
        j.entity = e;
        j.visible = visible;
        added();
        return true;
    }

    /** For F3's number of entities, when the game has read its own. */
    public static int others() {
        return count > 0 ? drawn : 0;
    }

    public static boolean takeBlock(BlockEntity e, float partial) {
        offered++;
        if (!ready() || Company.blocks != null) return false;
        Kind k = known(e);
        if (!k.crew) return false;
        job(k, partial).block = e;
        added();
        return true;
    }

    private static boolean ready() {
        return Feature.CROWD.on() && !Company.CLOSED && count < MAX && lastOffered >= FEWEST && camera != null && (count > 0 || crewReady(Minecraft.getInstance()));
    }

    private static Job job(Kind k, float partial) {
        if (count == jobs.length) jobs = Arrays.copyOf(jobs, count * 2);
        Job j = jobs[count];
        if (j == null) j = jobs[count] = new Job();
        j.by = -1;
        j.kind = k;
        j.partial = partial;
        j.visible = false;
        j.trouble = null;
        k.jobs++;
        return j;
    }

    private static void added() {
        count++;
        if (count % CHUNK == 0 && count - (current == null ? 0 : current.published) >= load) publish(true);
    }

    /** The game thread has seen all entities and block entities: the others can write while it reads the rest of the frame. */
    public static void collected() {
        if (count < CHUNK * 2) return;
        publish(true);
        current.closed = true; // nothing more comes: also the last incomplete group can be taken
    }

    /** A kind the crowd never takes, for things that only stay with the game in the state they are in. */
    private static final Kind GAME = new Kind(null, false);

    private static Kind known(Entity e, float partial, boolean visible) {
        Kind k = KNOWN.get(e.getType());
        if (k == null) {
            EntityRenderer<?, ?> r = games.getRenderer(e);
            // Text displays bring text: rare, and at home on the game thread.
            boolean crew = r != null && !(r instanceof DisplayRenderer.TextDisplayRenderer) && !(r instanceof FishingHookRenderer) && plain.entities.contains(e.getType()) && heard(e.getType(), r);
            KNOWN.put(e.getType(), k = new Kind(e.getType(), crew));
        }
        if (!k.crew || Company.GUESTS && !Company.known(e.getClass())) return GAME;
        // A map's colours go to the graphics card here, before another core reads the frame.
        return !(e instanceof ItemFrame f) || MapPages.ready(f, () -> visible || extractor.isEntityVisible(e, view, camX, camY, camZ, partial, fade)) ? k : GAME;
    }

    /** Nobody listens to the drawing of this kind. */
    private static boolean heard(EntityType<?> type, EntityRenderer<?, ?> r) {
        String who = Company.GUESTS ? Others.listener(r) : null;
        if (who != null) Company.stays(id(type), who);
        return who == null;
    }

    private static Kind known(BlockEntity e) {
        Kind k = KNOWN_BLOCKS.get(e.getType());
        if (k == null) {
            BlockEntityRenderer<?, ?> r = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(e);
            boolean crew = r != null && !(r instanceof AbstractSignRenderer) && !(r instanceof BlockEntityWithBoundingBoxRenderer) && plain.blocks.contains(e.getType())
                    && !(Company.GUESTS && (r instanceof SpawnerRenderer || r instanceof TrialSpawnerRenderer)); // may show any entity
            KNOWN_BLOCKS.put(e.getType(), k = new Kind(e.getType(), crew));
        }
        if (!k.crew) return k;
        Block b = e.getBlockState().getBlock();
        return b instanceof AbstractSkullBlock s && s.getType() == SkullBlock.Types.PLAYER || Company.GUESTS && !(Company.known(b) && Company.known(e.getClass())) ? GAME : k;
    }

    private static void publish(boolean wake) {
        Round r = current;
        if (r != null) {
            if (r.published == count) return;
            r.published = count;
            if (wake) wake();
            return;
        }
        BlockEntityRenderDispatcher b = Minecraft.getInstance().getBlockEntityRenderDispatcher();
        own.entities.prepare(games.camera, games.crosshairPickEntity);
        own.blocks.prepare(b.cameraPos);
        for (Crew w : crew) {
            w.hand.entities.prepare(games.camera, games.crosshairPickEntity);
            w.hand.blocks.prepare(b.cameraPos);
        }
        r = current = new Round(false, 0);
        r.published = count;
        if (wake) start(r);
    }

    private static void start(Round r) {
        round = r;
        wake();
    }

    /** One more core; when there is more to do than for one, it wakes the next. */
    static void wake() {
        for (Crew w : crew) {
            if (!w.parked) continue;
            LockSupport.unpark(w);
            return;
        }
    }

    // ---------------------------------------------------------------- the work (every core)

    /** Everything handed out so far. */
    private static void work(Round r, Hand h) {
        while (true) {
            int i = r.next.get(), p = r.published;
            if (i >= p) return;
            // Always whole groups of CHUNK: what one hand writes in one go stays in one piece.
            int end = Math.min(p, i + CHUNK);
            if (end - i < CHUNK && !r.closed) return;
            if (!r.next.compareAndSet(i, end)) continue;
            try {
                for (int k = i; k < end; k++) one(jobs[k], k, h);
            } finally {
                r.finished.through(end - i); // whatever happens: drop() waits for these
            }
        }
    }

    private static void one(Job j, int index, Hand h) {
        int from = h.callCount;
        h.begin(index);
        PoseStack poses = h.poses;
        try {
            Entity e = j.entity;
            if (e != null) {
                int left = Unseen.EVERYTHING;
                if (!j.visible && !extractor.isEntityVisible(e, view, camX, camY, camZ, j.partial, fade) || (left = Unseen.left(e, h.entities, j.partial)) == Unseen.NOTHING) {
                    e = null;
                } else {
                    j.visible = true;
                    if (Company.GUESTS) Company.check(e, h);
                    if (e.tickCount == 0) { // new in the world: it has not moved yet
                        e.xOld = e.getX();
                        e.yOld = e.getY();
                        e.zOld = e.getZ();
                    }
                    draw(e, j.partial, left, poses, h);
                    seen.incrementAndGet();
                }
            } else {
                BlockEntityRenderState s = read(h.blocks, j);
                if (s != null) {
                    var at = s.blockPos;
                    poses.pushPose();
                    poses.translate(at.getX() - camX, at.getY() - camY, at.getZ() - camZ);
                    draw(s, poses, h);
                    poses.popPose();
                }
            }
            h.keep();
            j.from = from;
            j.to = h.callCount;
            j.by = h.index;
        } catch (Throwable t) {
            // Nothing of it counts. The game thread draws it the game's way, and if it is really broken, the game finds out by itself.
            h.undo(from);
            while (!poses.isEmpty()) poses.popPose();
            Company.HandBack b = Company.handedBack(t);
            j.why = b == null ? null : b.why;
            j.once = b != null && b.once;
            j.trouble = t;
        }
    }

    /** As the game's dispatcher does it, without its crash report: an exception here only means that the game thread does it again. */
    @SuppressWarnings("unchecked")
    private static <S extends EntityRenderState> void draw(Entity e, float partial, int left, PoseStack poses, Hand h) {
        S s = (S) ((EntityRenderer<Entity, S>) h.entities.getRenderer(e)).createRenderState(e, partial);
        if (Company.GUESTS) Company.check(s, h);
        Tagging.Tagger tags = Tagging.tagger;
        if (tags == null) {
            draw(s, left, poses, h);
            return;
        }
        tags.enter(s);
        try {
            draw(s, left, poses, h);
        } finally {
            tags.exit();
        }
    }

    private static <S extends EntityRenderState> void draw(S s, int left, PoseStack poses, Hand h) {
        if (left == Unseen.TAG) { // behind a wall: only its name and leash
            Unseen.tag(h.entities, s, camera, s.x - camX, s.y - camY, s.z - camZ, poses, h);
            return;
        }
        EntityRenderer<?, ? super S> r = h.entities.getRenderer(s);
        Vec3 off = r.getRenderOffset(s);
        poses.pushPose();
        poses.translate(s.x - camX + off.x(), s.y - camY + off.y(), s.z - camZ + off.z());
        r.submit(s, poses, h, camera);
        if (s.displayFireAnimation) h.submitFlame(poses, s, Mth.rotationAroundAxis(Mth.Y_AXIS, camera.orientation, new Quaternionf()));
        if (s instanceof AvatarRenderState) poses.translate(-off.x(), -off.y(), -off.z());
        if (!s.shadowPieces.isEmpty()) h.submitShadow(poses, s.shadowRadius, s.shadowPieces);
        if (!(s instanceof AvatarRenderState)) poses.translate(-off.x(), -off.y(), -off.z());
        poses.popPose();
    }

    private static BlockEntityRenderState read(BlockEntityRenderDispatcher blocks, Job j) {
        return blocks.tryExtractRenderState(j.block, j.partial, null, false, view);
    }

    private static <S extends BlockEntityRenderState> void draw(S s, PoseStack poses, Hand h) {
        BlockEntityRenderer<?, S> r = h.blocks.getRenderer(s);
        if (r == null) return;
        Tagging.Tagger tags = Tagging.tagger;
        if (tags != null) tags.enter(s);
        try {
            r.submit(s, poses, h, camera);
        } finally {
            if (tags != null) tags.exit();
        }
    }

    /** Back to the game: it reads it now and draws it with everything the crowd never had (game thread). */
    private static void game(Job j) {
        again++;
        Throwable t = j.trouble;
        j.trouble = null;
        if (t != null) blame(j, t);
        if (j.entity != null) {
            if (!j.visible && !extractor.isEntityVisible(j.entity, view, camX, camY, camZ, j.partial, fade) || Unseen.left(j.entity, games, j.partial) == Unseen.NOTHING) return;
            state.entityRenderStates.add(extractor.extractEntity(j.entity, j.partial));
            seen.incrementAndGet();
        } else {
            BlockEntityRenderState s = read(Minecraft.getInstance().getBlockEntityRenderDispatcher(), j);
            if (s != null) state.blockEntityRenderStates.add(s);
        }
    }

    /** A kind that keeps coming back, or that is broken on another core, is not offered to the crowd any more. */
    private static void blame(Job j, Throwable t) {
        Kind k = j.kind;
        if (!k.crew || j.once) return;
        if (j.why == null) {
            k.crew = false;
            Company.stays(id(k.type), "an exception on another core");
            Log.error("Crowd: " + id(k.type) + " is drawn by the game thread from now on", t);
            if (++troubles == 8) Guard.fail(Feature.CROWD, t);
            return;
        }
        if (j.entity != null && !j.visible && !Company.askFirst) {
            Company.askFirst = true; // it was only the question whether it is in view
            Log.info("Crowd: " + Company.owner(j.why) + " has a say in which entities are visible, so the game thread asks first");
            return;
        }
        k.back++;
        // A wrapped one costs a crash report each time.
        if (t instanceof net.minecraft.ReportedException || k.back >= 6 && k.back * 4 > k.jobs) {
            k.crew = false;
            Company.stays(id(k.type), j.why.indexOf(' ') < 0 ? "patched by " + Company.owner(j.why) : j.why);
        }
        if (k.jobs > 1 << 20) {
            k.jobs >>= 1;
            k.back >>= 1;
        }
    }

    // ---------------------------------------------------------------- putting it together (game thread)

    /** Everything of one material: one draw. */
    static final class Sheet {
        final RenderType type;
        final int kind;
        int vertices;
        GpuBufferSlice place;
        PreparedRenderType prepared;

        Sheet(RenderType type, int kind) {
            this.type = type;
            this.kind = kind;
        }
    }

    public record Node(List<Sheet> sheets) implements SubmitNode {
        @Override
        public FeatureRendererType<Node> featureType() {
            return TYPE;
        }
    }

    public static final FeatureRendererType<Node> TYPE = FeatureRendererType.create("Antimatter Crowd");
    public static final FeatureRendererType<Late> LATE = FeatureRendererType.create("Antimatter Crowd, blended");

    /** One blended or sorted model, already written: a stretch of a hand's sheet. */
    public record Late(Hand.Sheet sheet, int from, int to, float distanceToCameraSq) implements TranslucentSubmit, BatchableSubmit {
        @Override
        public Object batchKey() {
            return sheet.type;
        }

        @Override
        public FeatureRendererType<Late> featureType() {
            return LATE;
        }
    }

    /** Finished vertices of a hand, lent to the game's buffer: it copies them to the graphics card straight from here. */
    private static final class Loan extends ByteBufferBuilder.Result {
        final Hand.Sheet sheet;
        final long address;
        int bytes;

        Loan(Hand.Sheet sheet, long address, int bytes) {
            sheet.bytes.super(0, 0, 0);
            this.sheet = sheet;
            this.address = address;
            this.bytes = bytes;
        }

        @Override
        public ByteBuffer byteBuffer() {
            return MemoryUtil.memByteBuffer(address, bytes);
        }

        @Override
        public int size() {
            return bytes;
        }

        @Override
        public void close() { // the hand keeps it
        }
    }

    /** Blended models: draws of the game's own buffer, one material after the other in the order it asks for (RenderTypeFeatureRenderer). */
    public static final class LateDrawer implements FeatureRenderer<Late> {
        private record Group(List<StagedVertexBuffer.Draw> draws, List<PreparedRenderType> types) {
        }

        private final List<Group> groups = new ArrayList<>();

        @Override
        public void prepareGroup(FeatureFrameContext context, List<Late> list, boolean ordered) {
            Group g = new Group(new ArrayList<>(), new ArrayList<>());
            groups.add(g);
            StagedVertexBuffer buffer = context.stagedVertexBuffer();
            StagedVertexBuffer.Draw draw = null;
            RenderType last = null;
            int kind = 0;
            for (Late l : list) {
                RenderType type = l.sheet.type;
                if (draw == null || last != type || kind != l.sheet.kind || !type.canConsolidateConsecutiveGeometry()) {
                    kind = l.sheet.kind;
                    PreparedRenderType prepared = type.prepare();
                    Tagging.Tagger tags = kind == 0 ? null : Tagging.tagger;
                    if (tags != null) prepared = tags.marked(prepared, kind);
                    int known = !ordered && type.canConsolidateConsecutiveGeometry() ? g.types.indexOf(prepared) : -1;
                    if (known >= 0) {
                        draw = g.draws.get(known);
                    } else {
                        boolean oit = Minecraft.getInstance().gameRenderer.useImprovedTransparency();
                        draw = buffer.appendDraw(type.format(), type.primitiveTopology(), type.sortOnUpload() && !oit ? RenderSystem.getProjectionType().vertexSorting() : null);
                        g.draws.add(draw);
                        g.types.add(prepared);
                    }
                    last = type;
                }
                int size = type.format().getVertexSize(), n = l.to - l.from, bytes = n * size;
                if (n == 0) continue;
                long at = l.sheet.bytes.pointer + (long) l.from * size;
                if (!draw.vertexBufferSlices.isEmpty() && draw.vertexBufferSlices.getLast() instanceof Loan before && before.sheet == l.sheet && before.address + before.bytes == at) before.bytes += bytes;
                else draw.vertexBufferSlices.add(new Loan(l.sheet, at, bytes));
                draw.vertexBufferSize += bytes;
                draw.vertexCount += n;
                draw.indexCount += type.primitiveTopology().indexCount(n);
            }
            for (StagedVertexBuffer.Draw d : g.draws) buffer.requestIndexCount(d);
        }

        @Override
        public void executeGroup(FeatureFrameContext context, OitStage stage, RenderPass pass, int group, List<Late> list, boolean ordered) {
            Group g = groups.get(group);
            for (int i = 0; i < g.draws.size(); i++) {
                StagedVertexBuffer.ExecuteInfo info = context.stagedVertexBuffer().getExecuteInfo(g.draws.get(i));
                if (info == null) continue;
                if (stage != null) g.types.get(i).drawFromBufferOit(info, stage, pass);
                else g.types.get(i).drawFromBuffer(info, pass);
            }
        }

        @Override
        public void finishExecute(FeatureFrameContext context) {
            groups.clear();
        }
    }

    private static long[] copyFrom = new long[1024], copyTo = new long[1024], copySize = new long[1024];
    private static int copyCount, taskCount;
    /** Copies are handed out in pieces of about TASK bytes: where each begins. */
    private static int[] tasks = new int[256];
    private static final int TASK = 48 << 10;

    private static void copy(Round r) {
        for (int k; (k = r.next.getAndIncrement()) < r.all; ) {
            for (int i = tasks[k], end = tasks[k + 1]; i < end; i++) MemoryUtil.memCopy(copyFrom[i], copyTo[i], copySize[i]);
            r.finished.through(1);
        }
    }

    private static void wait(Round r, int all) {
        if (r.finished.get() >= all) return;
        long t = System.nanoTime();
        done(r.finished, all);
        waitNs += System.nanoTime() - t;
    }

    /** How many jobs of a round are done, and who sleeps until enough of them are. */
    static final class Count extends AtomicInteger {
        private volatile Thread waiter;
        private volatile int all;

        /** A core is through with {@code n} more. */
        void through(int n) {
            int now = addAndGet(n);
            Thread w = waiter;
            if (w != null && now >= all) LockSupport.unpark(w);
        }
    }

    /**
     * Waits for what others have begun. Who has it may need this very core, so after a moment it is let go of: asleep, never
     * by Thread.yield, which gives it to a worker of the lowest class until the next clock tick, 4 ms later.
     */
    static void done(Count finished, int all) {
        long t = System.nanoTime();
        while (finished.get() < all) {
            if (System.nanoTime() - t < spin) {
                Thread.onSpinWait();
                continue;
            }
            finished.all = all;
            finished.waiter = Thread.currentThread();
            if (finished.get() < all) LockSupport.parkNanos(finished, 200_000L);
            finished.waiter = null;
        }
    }

    /** The end of reading (game thread): from here on nobody looks at the world any more. */
    public static void read() {
        if (count == 0 || complete) return;
        try {
            publish(current != null); // a handful that nobody was woken for: this core does them
            Round r = current;
            r.closed = true;
            work(r, own);
            wait(r, count);
            for (int i = 0; i < count; i++) {
                Job j = jobs[i];
                if (j.by < 0) game(j);
            }
            current = null;
            drawn = seen.getAndSet(0);
            complete = true;
        } catch (net.minecraft.ReportedException e) {
            drop();
            throw e; // what the game does with a broken entity
        } catch (Throwable t) {
            Guard.fail(Feature.CROWD, t);
            drop();
        }
    }

    /** When the game begins to note down entities (drawing half): ours come first, as they did in its list. */
    public static void finish(SubmitNodeStorage main) {
        if (!Lane.here()) read();
        if (count == 0 || !complete) return;
        try {
            for (int i = 0; i < count; i++) {
                Job j = jobs[i];
                if (j.by < 0) continue; // given back to the game
                Hand h = j.by == 0 ? own : crew[j.by - 1].hand;
                for (int k = j.from; k < j.to; k++) h.calls[k].accept(main);
                callsMade += j.to - j.from;
            }
            together(main);
            frames++;
            taken += count;
        } catch (Throwable t) {
            Guard.fail(Feature.CROWD, t);
        } finally {
            if (!Lane.here()) drop();
        }
    }

    private record Stretch(int job, Hand.Sheet sheet, int from, int to) {
    }

    private static void together(SubmitNodeStorage main) {
        copied(); // of an earlier picture in the same frame
        TreeMap<Integer, Map<Object, List<Stretch>>> layers = new TreeMap<>();
        Map<Object, List<Stretch>> shadows = new HashMap<>(), flat = new HashMap<>();
        gather(own, layers, shadows, flat);
        for (Crew w : crew) gather(w.hand, layers, shadows, flat);
        long total = 0;
        List<Sheet> all = new ArrayList<>();
        List<List<Stretch>> parts = new ArrayList<>();
        for (var e : layers.entrySet()) {
            List<Sheet> list = sheets(e.getValue(), all, parts);
            if (!list.isEmpty()) main.order(e.getKey()).solid.submit(new Node(list));
        }
        List<Sheet> s = sheets(shadows, all, parts);
        if (!s.isEmpty()) main.order(0).shadows.submit(new Node(s));
        List<Sheet> m = sheets(flat, all, parts);
        if (!m.isEmpty()) main.order(0).translucentCustomGeometry.submit(new Node(m));
        if (all.isEmpty()) return;
        for (Sheet x : all) total += (long) x.vertices * x.type.format().getVertexSize() + 15 & ~15L;
        GpuBufferSlice.MappedView view = RenderSystem.getDevice().createCommandEncoder().transientMemory().allocateGpuMapped(total, 16, GpuBuffer.USAGE_VERTEX);
        GpuBufferSlice slice = view.slice();
        long to = MemoryUtil.memAddress(view.data()), at = slice.offset();
        copyCount = 0;
        for (int i = 0; i < all.size(); i++) {
            Sheet x = all.get(i);
            int size = x.type.format().getVertexSize();
            at = at + 15 & ~15L;
            x.place = new GpuBufferSlice(slice.buffer(), at, (long) x.vertices * size);
            for (Stretch p : parts.get(i)) {
                long n = (long) (p.to - p.from) * size;
                if (copyCount == copyFrom.length) {
                    copyFrom = Arrays.copyOf(copyFrom, copyCount * 2);
                    copyTo = Arrays.copyOf(copyTo, copyCount * 2);
                    copySize = Arrays.copyOf(copySize, copyCount * 2);
                }
                copyFrom[copyCount] = p.sheet.address + (long) p.from * size;
                copyTo[copyCount] = to + at - slice.offset();
                copySize[copyCount++] = n;
                at += n;
            }
        }
        bytes += total;
        taskCount = 0;
        long filled = TASK;
        for (int i = 0; i < copyCount; i++) {
            if (filled >= TASK) {
                if (taskCount + 2 > tasks.length) tasks = Arrays.copyOf(tasks, taskCount * 2);
                tasks[taskCount++] = i;
                filled = 0;
            }
            filled += copySize[i];
        }
        tasks[taskCount] = copyCount;
        Round r = new Round(true, taskCount);
        copies = r;
        copyInto = view;
        if (taskCount > 3) start(r);
        // Vulkan reads this memory only once the frame is sent: until then the game thread has better things to do.
        if (taskCount <= 3 || !Occlusion.vulkan()) copied();
    }

    private static volatile Round copies;
    private static GpuBufferSlice.MappedView copyInto;

    /** Before the frame is sent to the graphics card, or the vertices are thrown away: all of them have arrived. */
    public static void copied() {
        Round r = copies;
        if (r == null) return;
        copies = null;
        copy(r);
        wait(r, r.all);
        copyInto.close();
        copyInto = null;
    }

    /** What shares a draw: a material, and for a shader pack the kind of thing. */
    private record Material(RenderType type, int kind) {
    }

    private static void gather(Hand h, TreeMap<Integer, Map<Object, List<Stretch>>> layers, Map<Object, List<Stretch>> shadows, Map<Object, List<Stretch>> flat) {
        for (Hand.Sheet s : h.sheets) {
            if (s.runCount == 0 || s.late) continue;
            s.address = ((BufferBuilderModelAccess) (Object) s.open).antimatter$mBuffer().pointer;
            Map<Object, List<Stretch>> m = s.shadow ? shadows : s.flat ? flat : layers.computeIfAbsent(s.order, k -> new HashMap<>());
            List<Stretch> l = m.computeIfAbsent(s.kind == 0 ? s.type : new Material(s.type, s.kind), k -> new ArrayList<>());
            for (int i = 0; i < s.runCount; i++) l.add(new Stretch(s.runs[i * 3], s, s.runs[i * 3 + 1], s.runs[i * 3 + 2]));
        }
    }

    private static List<Sheet> sheets(Map<Object, List<Stretch>> of, List<Sheet> all, List<List<Stretch>> parts) {
        List<Map.Entry<Object, List<Stretch>>> sorted = new ArrayList<>(of.entrySet());
        for (var e : sorted) e.getValue().sort(Comparator.comparingInt(Stretch::job));
        sorted.sort(Comparator.comparingInt(e -> e.getValue().getFirst().job)); // materials in the order they first came up
        List<Sheet> out = new ArrayList<>(sorted.size());
        for (var e : sorted) {
            Hand.Sheet first = e.getValue().getFirst().sheet;
            Sheet x = new Sheet(first.type, first.kind);
            for (Stretch p : e.getValue()) x.vertices += p.to - p.from;
            out.add(x);
            all.add(x);
            parts.add(e.getValue());
        }
        return out;
    }

    /** What the cores wrote for the {@link Relay} was taken over. */
    static void relayed() {
        if (crew != null) for (Crew w : crew) w.relay.clear();
    }

    private static void drop() {
        Round r = current;
        if (r != null) {
            r.closed = true;
            int left = r.next.getAndSet(Integer.MAX_VALUE / 2), claimed = Math.min(left, r.published);
            done(r.finished, claimed); // nobody may still write
        }
        current = null;
        complete = false;
        for (int i = 0; i < count; i++) {
            jobs[i].entity = null;
            jobs[i].block = null;
            jobs[i].trouble = null;
        }
        count = 0;
    }

    /** Another world, or none: nothing here may keep the old one in memory. Render thread. */
    public static void forget() {
        drop();
        copied();
        camera = null;
        state = null;
        extractor = null;
        viewer = null;
        view = null;
        if (own != null) own.entities.prepare(null, null);
        if (crew != null) for (Crew w : crew) {
            Hand h = w.hand;
            if (h != null) h.entities.prepare(null, null);
        }
    }

    private static void clear() {
        if (own != null) own.clear(frames);
        if (crew != null) for (Crew w : crew) if (w.hand != null) w.hand.clear(frames);
    }

    /** How the game draws a {@link Node}. */
    public static final class Drawer implements FeatureRenderer<Node> {
        private final List<List<Sheet>> groups = new ArrayList<>();

        @Override
        public void prepareGroup(FeatureFrameContext context, List<Node> nodes, boolean ordered) {
            List<Sheet> list = new ArrayList<>();
            for (Node n : nodes) list.addAll(n.sheets);
            for (Sheet s : list) {
                s.prepared = s.type.prepare();
                RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).getBuffer(s.vertices / 4 * 6);
            }
            groups.add(list);
        }

        @Override
        public void executeGroup(FeatureFrameContext context, OitStage stage, RenderPass pass, int group, List<Node> nodes, boolean ordered) {
            for (Sheet s : groups.get(group)) {
                RenderPipeline pipeline = s.prepared.pipelineProvider().apply(stage);
                if (pipeline == null) continue;
                Tagging.drawing = s.kind;
                pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("DynamicTransforms", s.prepared.dynamicTransforms());
                pass.setVertexBuffer(0, s.place);
                for (PreparedRenderType.Texture x : s.prepared.textures()) pass.setUniform(x.name(), x.textureView(), x.sampler());
                var quads = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
                pass.setIndexBuffer(quads.getBuffer(), quads.type());
                pass.drawIndexed(s.vertices / 4 * 6, 1, 0, 0, 0);
                draws++;
            }
            Tagging.drawing = 0;
        }

        @Override
        public void finishExecute(FeatureFrameContext context) {
            groups.clear();
        }
    }

    public static String stats() {
        long f = Math.max(1, frames), sorted = own == null ? 0 : own.sortedLayers;
        if (crew != null) for (Crew w : crew) if (w.hand != null) sorted += w.hand.sortedLayers;
        return String.format(Locale.ROOT, "Crowd: %d frames, %.0f entities each, %d given back to the game, %.0f calls left to it (%.0f of them sorted layers that are written already), %.0f draws, %.0f KB, waited %.3f ms, %d more cores%s",
                frames, (double) taken / f, again, (double) callsMade / f, (double) sorted / f, (double) draws / f, bytes / 1024.0 / f, waitNs / 1e6 / f, crew == null ? 0 : crew.length, troubles > 0 ? ", " + troubles + " troubles" : "");
    }
}
