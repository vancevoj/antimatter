package rip.antimatter.modern;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import rip.antimatter.api.ShaderBridge;
import rip.antimatter.core.Feature;
import rip.antimatter.core.ForeignPatches;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.blockentity.BellRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import net.minecraft.client.renderer.blockentity.DecoratedPotRenderer;
import net.minecraft.client.renderer.blockentity.HangingSignRenderer;
import net.minecraft.client.renderer.blockentity.LecternRenderer;
import net.minecraft.client.renderer.blockentity.ShulkerBoxRenderer;
import net.minecraft.client.renderer.blockentity.SkullBlockRenderer;
import net.minecraft.client.renderer.blockentity.StandingSignRenderer;
import net.minecraft.client.renderer.blockentity.state.BellRenderState;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.blockentity.state.ChestRenderState;
import net.minecraft.client.renderer.blockentity.state.DecoratedPotRenderState;
import net.minecraft.client.renderer.blockentity.state.LecternRenderState;
import net.minecraft.client.renderer.blockentity.state.ShulkerBoxRenderState;
import net.minecraft.client.renderer.blockentity.state.SignRenderState;
import net.minecraft.client.renderer.blockentity.state.SkullBlockRenderState;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.FeatureRenderer;
import net.minecraft.client.renderer.feature.FeatureRendererType;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemFrameRenderer;
import net.minecraft.client.renderer.entity.state.ItemFrameRenderState;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.item.BundleSelectedItemSpecialRenderer;
import net.minecraft.client.renderer.item.ConditionalItemModel;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.RangeSelectItemModel;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.client.renderer.item.properties.conditional.ConditionalItemModelProperty;
import net.minecraft.client.renderer.item.properties.conditional.ExtendedView;
import net.minecraft.client.renderer.item.properties.conditional.IsKeybindDown;
import net.minecraft.client.renderer.item.properties.numeric.BundleFullness;
import net.minecraft.client.renderer.item.properties.numeric.Count;
import net.minecraft.client.renderer.item.properties.numeric.CustomModelDataProperty;
import net.minecraft.client.renderer.item.properties.numeric.Damage;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.DecoratedPotBlockEntity;
import net.minecraft.world.level.block.entity.LidBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Chests, shulker boxes, signs, pots, skulls, bells, lecterns and item frames that do nothing stay on the graphics card
 * ({@code replay.be}). The game reads, poses and writes every one of them again in every frame. Here the finished
 * vertices of a section's block entities are kept, with places counted from the corner of their part of the world, and
 * a frame only says which stretches of them to draw; the graphics card adds where that corner is seen from.
 *
 * <p>Kept vertices belong to one state of the thing (what its renderer reads, light included). The state is read again
 * when the game marks the section as changed (blocks, light), when a packet for the block entity arrives, and now and
 * then without a reason; whether something moves (a lid, a bell) is asked once per tick. Whatever differs, moves or is
 * being broken goes the game's way in that very frame, and gets new kept vertices once it has been still for a while.
 *
 * <p>Two halves: everything up to {@link #finish} reads the world and belongs to the thread that extracts a frame;
 * {@link Frame} carries what the drawing half needs, and only that half touches the buffers.
 */
public final class Resting {
    /** Places are counted from the corner of a cube of 64 blocks: small numbers, so that the sum is as exact as the game's. */
    private static final int REGION = 6;
    private static final int CHEST = 0, SHULKER = 1, POT = 2, SKULL = 3, BELL = 4, SIGN = 5, LECTERN = 6, FRAME = 100;
    /** How long without a change before new vertices are written, and how long out of view before they are given back (twentieths of a second). */
    private static final int STILL = 10, FORGET = 400;
    /** A section is read again without a reason every so many twentieths of a second. */
    private static final int AGAIN = 40;
    /** Time for writing new vertices per frame. */
    private static final long BUDGET = 300_000;

    static final class Entry {
        final BlockEntity be;
        final int kind;
        final double x, y, z;
        /** What the vertices were written from, and what it looks like now when that is something else. */
        BlockEntityRenderState kept, wanted;
        BlockEntity partner;
        /** Counts the times its vertices were written: older stretches are void. */
        int written;
        int since;
        boolean active, moves, broken, never, glows;
        // ---- an item frame instead of a block entity
        final ItemFrame frame;
        Site site;
        ItemFrameRenderState keptFrame, wantedFrame;
        ItemStack stack;
        int turned;
        Object model, wantedModel;
        Heap[] heaps = {};
        int[] stretches = {};

        Entry(ItemFrame f) {
            be = null;
            kind = FRAME;
            frame = f;
            x = f.getX();
            y = f.getY();
            z = f.getZ();
        }

        Entry(BlockEntity be, int kind) {
            this.be = be;
            this.kind = kind;
            frame = null;
            BlockPos p = be.getBlockPos();
            x = p.getX() + 0.5;
            y = p.getY() + 0.5;
            z = p.getZ() + 0.5;
        }
    }

    /** The vertices of one render type in one part of the world. */
    static final class Heap {
        final RenderType type;
        final int rx, ry, rz;
        /** Free stretches, first and count, sorted. */
        int[] holes = new int[16];
        int holeCount, size, live;
        // what this frame draws of it
        int[] runs = new int[32];
        int runCount;
        /** Drawing half only. */
        GpuBuffer buffer;

        Heap(RenderType type, int rx, int ry, int rz) {
            this.type = type;
            this.rx = rx;
            this.ry = ry;
            this.rz = rz;
        }

        int take(int n) {
            live += n;
            for (int i = 0; i < holeCount; i++) {
                if (holes[i * 2 + 1] < n) continue;
                int at = holes[i * 2];
                holes[i * 2] += n;
                if ((holes[i * 2 + 1] -= n) == 0) {
                    System.arraycopy(holes, i * 2 + 2, holes, i * 2, (holeCount - i - 1) * 2);
                    holeCount--;
                }
                return at;
            }
            int at = size;
            if (holeCount > 0 && holes[holeCount * 2 - 2] + holes[holeCount * 2 - 1] == size) at = holes[--holeCount * 2];
            size = at + n;
            return at;
        }

        void give(int first, int n) {
            live -= n;
            int i = 0;
            while (i < holeCount && holes[i * 2] < first) i++;
            boolean before = i > 0 && holes[i * 2 - 2] + holes[i * 2 - 1] == first, after = i < holeCount && first + n == holes[i * 2];
            if (before && after) {
                holes[i * 2 - 1] += n + holes[i * 2 + 1];
                System.arraycopy(holes, i * 2 + 2, holes, i * 2, (holeCount - i - 1) * 2);
                holeCount--;
            } else if (before) {
                holes[i * 2 - 1] += n;
            } else if (after) {
                holes[i * 2] = first;
                holes[i * 2 + 1] += n;
            } else {
                if (holeCount * 2 + 2 > holes.length) holes = Arrays.copyOf(holes, holes.length * 2);
                System.arraycopy(holes, i * 2, holes, i * 2 + 2, (holeCount - i) * 2);
                holes[i * 2] = first;
                holes[i * 2 + 1] = n;
                holeCount++;
            }
        }

        void run(int first, int n) {
            int at = runCount * 2;
            if (at > 0 && runs[at - 2] + runs[at - 1] == first) {
                runs[at - 1] += n;
                return;
            }
            if (at + 2 > runs.length) runs = Arrays.copyOf(runs, at * 2);
            runs[at] = first;
            runs[at + 1] = n;
            runCount++;
        }
    }

    /** What was written in one go: stretches of one heap, each of one thing. */
    private static final class Piece {
        final Heap heap;
        final int first, count;
        final Entry[] of;
        final int[] written, from, to;
        /** No holes in it (what a refused thing wrote is a hole). */
        final boolean full;

        Piece(Heap heap, int first, int count, Entry[] of, int[] from, int[] to) {
            this.heap = heap;
            this.first = first;
            this.count = count;
            this.of = of;
            this.from = from;
            this.to = to;
            written = new int[of.length];
            int end = 0;
            boolean gapless = true;
            for (int i = 0; i < of.length; i++) {
                written[i] = of[i].written;
                gapless &= from[i] == end;
                end = to[i];
            }
            full = gapless && end == count;
        }

        boolean dead() {
            for (int i = 0; i < of.length; i++) if (of[i].written == written[i]) return false;
            return true;
        }
    }

    private static final class Site {
        final long node;
        List<BlockEntity> list;
        Entry[] entries = NONE;
        final List<Piece> pieces = new ArrayList<>();
        /** What the game draws itself. */
        List<BlockEntity> rest = List.of();
        int active, beat, seen;
        /** Read everything again; make {@link #rest} again; something waits for new vertices; something glows. */
        boolean changed = true, stale, wants, glows, broken;
        double x0, y0, z0, x1, y1, z1;

        Site(long node) {
            this.node = node;
        }
    }

    private static final Entry[] NONE = {};
    private static final Long2ObjectOpenHashMap<Site> SITES = new Long2ObjectOpenHashMap<>();
    /** Item frames by the section they hang in. */
    private static final Long2ObjectOpenHashMap<Site> FRAMES = new Long2ObjectOpenHashMap<>();
    private static final Map<RenderType, List<Heap>> HEAPS = new IdentityHashMap<>();
    private static final List<Site> DRAWN = new ArrayList<>(), WANTING = new ArrayList<>(), TIDY = new ArrayList<>();
    private static final ConcurrentLinkedQueue<Long> FROM_ELSEWHERE = new ConcurrentLinkedQueue<>();
    private static final Class<?>[] RENDERERS = {ChestRenderer.class, ShulkerBoxRenderer.class, DecoratedPotRenderer.class, SkullBlockRenderer.class, BellRenderer.class, StandingSignRenderer.class, HangingSignRenderer.class, LecternRenderer.class};

    private static volatile boolean stale = true;
    private static boolean on, breaking, scoping, filtering, unicode, variants;
    private static BlockEntityRenderDispatcher game;
    /** Renderers of our own, so that nobody else poses the models meanwhile. By {@link #RENDERERS}; null: this kind stands back. */
    private static final BlockEntityRenderer<?, ?>[] OWN = new BlockEntityRenderer[RENDERERS.length];
    private static ClientLevel level;
    private static CameraRenderState camera;
    private static Entity eye;
    private static double cx, cy, cz;
    private static float partial;
    /** Twentieths of a second, and a number that also changes with every tick of the world. */
    private static int tick, beat;
    private static long lastTime;
    private static Frame frame;

    private static long frames, drawnSum, restSum, writtenCount, readCount, runSum, uploaded, frameSum;

    private Resting() {
    }

    // ---------------------------------------------------------------- what tells us about changes

    /** The game made new renderers. */
    public static void reloaded(BlockEntityRenderDispatcher d) {
        if (game == null || d == game) stale = true;
    }

    /** Blocks or light of a section changed. */
    public static void touched(int x, int y, int z) {
        if (!RenderSystem.isOnRenderThread()) {
            if (on) FROM_ELSEWHERE.add(SectionPos.asLong(x, y, z));
            return;
        }
        if (!SITES.isEmpty() || !FRAMES.isEmpty()) changed(SectionPos.asLong(x, y, z));
    }

    private static void changed(long node) {
        Site s = SITES.get(node), f = FRAMES.get(node);
        if (s != null) s.changed = true;
        if (f != null) f.changed = true;
    }

    public static void touched(BlockPos p) {
        touched(p.getX() >> 4, p.getY() >> 4, p.getZ() >> 4);
    }

    // ---------------------------------------------------------------- one frame, reading

    /** Before the entities and block entities of a frame. */
    public static void begin(LevelRenderState state, CameraRenderState c, ClientLevel now) {
        if (state.antimatter$resting != null) frame = state.antimatter$resting; // that one was never drawn: what it brings must not get lost
        state.antimatter$resting = null;
        DRAWN.clear();
        WANTING.clear();
        TIDY.forEach(Resting::tidy);
        TIDY.clear();
        USED.clear();
        framesDrawn = 0;
        Minecraft mc = Minecraft.getInstance();
        on = Feature.REPLAY_BE.on() && Shaders.offsets() && !ShaderBridge.packActive() && !c.isPanoramicMode;
        boolean uni = mc.options.forceUnicodeFont().get(), var = mc.options.japaneseGlyphVariants().get();
        if (stale || now != level || !on || uni != unicode || var != variants) {
            unicode = uni;
            variants = var;
            clear();
            level = now;
            if (stale && on) renew(mc);
        }
        if (!on) return;
        camera = c;
        cx = c.pos.x;
        cy = c.pos.y;
        cz = c.pos.z;
        eye = mc.getCameraEntity();
        pointedAt = game.entityRenderer.crosshairPickEntity;
        scoping = mc.player != null && mc.options.getCameraType().isFirstPerson() && mc.player.isScoping();
        breaking = !now.destructionProgress().isEmpty();
        boolean filter = mc.isTextFilteringEnabled();
        if (filter != filtering) {
            filtering = filter;
            for (Site s : SITES.values()) s.changed = true;
        }
        for (Long n; (n = FROM_ELSEWHERE.poll()) != null; ) changed(n);
        // The world's own clock stands still under /tick freeze, so durations are counted by a clock of our own.
        int at = (int) (System.nanoTime() / 50_000_000L);
        if (now.getGameTime() != lastTime || at != tick) beat++;
        lastTime = now.getGameTime();
        if (at != tick) {
            tick = at;
            if (tick % 64 == 0) forget();
        }
    }

    /** Before the block entities of a frame. */
    public static void blocks(float partialTick) {
        partial = partialTick;
    }

    // ---------------------------------------------------------------- item frames

    private static int framesDrawn;
    private static ItemFrameRenderer<ItemFrame> ownFrames;
    private static final TrackingItemStackRenderState ITEM = new TrackingItemStackRenderState();

    /** The game is about to ask whether this frame is in view. True: that is done here, and it is drawn from what was kept. */
    public static boolean frame(ItemFrame f, LevelExtractor self, Frustum view, float partialTick, long fade) {
        if (!on || ownFrames == null) return false;
        try {
            Entry e = f.antimatter$rest instanceof Entry x && x.site != null ? x : null;
            if (e == null) {
                if (f.getItem().has(DataComponents.MAP_ID) || !self.isEntityVisible(f, view, cx, cy, cz, partialTick, fade)) return false; // maps change
                f.antimatter$rest = e = new Entry(f);
                long node = SectionPos.asLong(f.blockPosition());
                Site s = FRAMES.get(node);
                if (s == null) FRAMES.put(node, s = new Site(node));
                s.entries = Arrays.copyOf(s.entries, s.entries.length + 1);
                s.entries[s.entries.length - 1] = e;
                s.changed = true;
                s.seen = tick;
                e.site = s;
            }
            Site s = e.site;
            s.seen = tick;
            if (s.beat != beat) {
                s.beat = beat;
                s.changed |= Math.floorMod(s.node * 0x9E3779B97F4A7C15L >>> 40, AGAIN) == Math.floorMod(tick, AGAIN);
            }
            if (s.changed) readFrames(s);
            if (f.getItem() != e.stack || f.getRotation() != e.turned || f.getX() != e.x || f.getY() != e.y || f.getZ() != e.z) {
                readFrames(s);
                if (e.site == null) return false; // it hangs somewhere else now
            }
            if (s.wants && !WANTING.contains(s)) WANTING.add(s);
            // Names, outlines and flames come and go with the player's eyes: these frames are the game's.
            if (e.keptFrame == null || e.wantedFrame != null || pointedAt == f || f.displayFireAnimation() || Minecraft.getInstance().shouldEntityAppearGlowing(f)) return false;
            if (!self.isEntityVisible(f, view, cx, cy, cz, partialTick, fade)) return true;
            framesDrawn++;
            for (int i = 0; i < e.heaps.length; i++) {
                Heap h = e.heaps[i];
                if (h.runCount == 0) USED.add(h);
                h.run(e.stretches[i * 2], e.stretches[i * 2 + 1]);
            }
            return true;
        } catch (Throwable t) {
            Guard.fail(Feature.REPLAY_BE, t);
            return false;
        }
    }

    private static Entity pointedAt;

    private static void readFrames(Site s) {
        s.changed = s.wants = false;
        int left = 0;
        for (Entry e : s.entries) {
            ItemFrame f = e.frame;
            if (f.isRemoved() || f.level() != level || f.getX() != e.x || f.getY() != e.y || f.getZ() != e.z || f.antimatter$rest != e) {
                e.written++;
                e.site = null;
                continue;
            }
            s.entries[left++] = e;
            readCount++;
            e.stack = f.getItem();
            e.turned = f.getRotation();
            game.itemModelResolver.updateForNonLiving(ITEM, e.stack, ItemDisplayContext.FIXED, f);
            List<?> model = List.copyOf((List<?>) ITEM.getModelIdentity());
            boolean moves = !still(model) || e.stack.has(DataComponents.MAP_ID);
            ItemFrameRenderState now = moves ? null : ownFrames.createRenderState(f, 1);
            if (now != null) {   // asked anew in every frame
                now.nameTag = now.scoreText = null;
                now.outlineColor = 0;
                now.displayFireAnimation = false;
            }
            if (now == null || now.leashStates != null || now.passengerOffset != null) {
                e.keptFrame = e.wantedFrame = null;
                e.written++;
                e.since = tick;
                continue;
            }
            if (e.keptFrame != null && model.equals(e.model) && same(e.keptFrame, now)) {
                e.wantedFrame = null;
                continue;
            }
            if (e.wantedFrame == null || !model.equals(e.wantedModel) || !same(e.wantedFrame, now)) {
                e.wantedFrame = now;
                e.wantedModel = model;
                e.since = tick;
                e.never = false;
            }
            s.wants |= !e.never;
        }
        if (left < s.entries.length) {
            s.entries = Arrays.copyOf(s.entries, left);
            tidy(s);
        }
    }

    private static boolean same(ItemFrameRenderState a, ItemFrameRenderState b) {
        return a.lightCoords == b.lightCoords && a.direction == b.direction && a.rotation == b.rotation && a.isGlowFrame == b.isGlowFrame && a.isInvisible == b.isInvisible && a.x == b.x && a.y == b.y && a.z == b.z;
    }

    /** Nothing on the way to this item's model looks at the time, the place or the keyboard. */
    private static boolean still(List<?> model) {
        for (Object o : model) {
            if (o instanceof RangeSelectItemModel r && !(r.property instanceof Damage || r.property instanceof Count || r.property instanceof BundleFullness || r.property instanceof CustomModelDataProperty)) return false;
            if (o instanceof ConditionalItemModel c && (!(c.property instanceof ConditionalItemModelProperty) || c.property instanceof IsKeybindDown || c.property instanceof ExtendedView)) return false;
            if (o instanceof BundleSelectedItemSpecialRenderer || o instanceof ItemModel && !o.getClass().getName().startsWith("net.minecraft.")) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- block entities

    /** The block entities of a section in view the game is to draw itself. The others are ours in this frame. */
    public static List<BlockEntity> left(RenderSection section, List<BlockEntity> all) {
        // Another list than the section's own: nobody can see the section (Unseen), and what is left of it is not ours.
        if (!on || all.isEmpty() || section.getSectionMesh().getRenderableBlockEntities() != all) return all;
        try {
            long node = section.getSectionNode();
            Site s = SITES.get(node);
            if (s == null) {
                if (all.size() < 2) return all;
                SITES.put(node, s = new Site(node));
                s.beat = beat;
            }
            if (s.list != all) look(s, all);
            if (s.entries.length == 0) return all;
            s.seen = tick;
            if (!s.changed && s.beat != beat) s.changed = moved(s) || Math.floorMod(node * 0x9E3779B97F4A7C15L >>> 40, AGAIN) == Math.floorMod(tick, AGAIN);
            s.beat = beat;
            if (s.changed) read(s);
            if (breaking || s.broken) broken(s);
            if (s.glows) glow(s);
            if (s.stale) rest(s);
            if (s.wants) WANTING.add(s);
            if (s.active == 0) return all;
            DRAWN.add(s);
            return s.rest;
        } catch (Throwable t) {
            Guard.fail(Feature.REPLAY_BE, t);
            return all;
        }
    }

    /** The section has another list: keep what is known about those that stayed. */
    private static void look(Site s, List<BlockEntity> all) {
        Entry[] old = s.entries;
        Map<BlockEntity, Entry> known = null;
        List<Entry> out = new ArrayList<>(all.size());
        s.x0 = s.y0 = s.z0 = Double.MAX_VALUE;
        s.x1 = s.y1 = s.z1 = -Double.MAX_VALUE;
        int at = 0;
        for (BlockEntity be : all) {
            int kind = kind(be);
            if (kind < 0) continue;
            Entry e = at < old.length && old[at].be == be ? old[at] : null;
            if (e == null && old.length > 0) {
                if (known == null) {
                    known = new IdentityHashMap<>();
                    for (Entry x : old) known.put(x.be, x);
                }
                e = known.get(be);
            }
            if (e == null) e = new Entry(be, kind);
            at++;
            out.add(e);
            s.x0 = Math.min(s.x0, e.x);
            s.y0 = Math.min(s.y0, e.y);
            s.z0 = Math.min(s.z0, e.z);
            s.x1 = Math.max(s.x1, e.x);
            s.y1 = Math.max(s.y1, e.y);
            s.z1 = Math.max(s.z1, e.z);
        }
        Entry[] next = out.toArray(NONE);
        if (old.length > 0) {
            Map<Entry, Boolean> stays = new IdentityHashMap<>();
            for (Entry e : next) stays.put(e, true);
            for (Entry e : old) if (!stays.containsKey(e)) e.written++;
            tidy(s);
        }
        s.list = all;
        s.entries = next;
        s.changed = s.stale = true;
    }

    private static final Map<BlockEntityRenderer<?, ?>, Boolean> GUEST = new IdentityHashMap<>();

    private static int kind(BlockEntity be) {
        BlockEntityRenderer<?, ?> r = game.getRenderer(be);
        if (r == null || Company.GUESTS && (!Company.known(be.getClass()) || !Company.known(be.getBlockState().getBlock()) || GUEST.computeIfAbsent(r, k -> Company.guest(k) != null))) return -1;
        for (int i = 0; i < RENDERERS.length; i++) if (r.getClass() == RENDERERS[i]) return OWN[i] == null ? -1 : i;
        return -1;
    }

    /** The renderers of both kinds of signs are two classes with one kind of state. */
    private static int family(int kind) {
        return kind == 6 ? SIGN : kind == 7 ? LECTERN : kind;
    }

    /** Is something about it moving, so that every frame looks different? */
    private static boolean moves(Entry e) {
        return switch (family(e.kind)) {
            case CHEST -> open(e.be) || e.partner != null && open(e.partner);
            case SHULKER -> e.be instanceof ShulkerBoxBlockEntity b && (b.getProgress(0) != 0 || b.getProgress(1) != 0);
            case POT -> e.be instanceof DecoratedPotBlockEntity b && b.lastWobbleStyle != null && lastTime - b.wobbleStartedAtTick <= b.lastWobbleStyle.duration + 1;
            case SKULL -> e.be instanceof SkullBlockEntity b && b.getAnimation(0) != b.getAnimation(1);
            case BELL -> e.be instanceof BellBlockEntity b && b.shaking;
            default -> false;
        };
    }

    private static boolean open(BlockEntity be) {
        return be instanceof LidBlockEntity l && (l.getOpenNess(0) != 0 || l.getOpenNess(1) != 0);
    }

    /** Once per tick and section in view. */
    private static boolean moved(Site s) {
        for (Entry e : s.entries) {
            if (moves(e) != e.moves) return true;
            if (e.wanted != null && !e.never) return true;
            if (e.kept instanceof SignRenderState k && e.be instanceof SignBlockEntity b && (b.getText(SignTextSlot.FRONT) != k.frontText || b.getText(SignTextSlot.BACK) != k.backText)) return true;
        }
        return false;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockEntityRenderState state(Entry e) {
        if (!e.be.hasLevel() || !e.be.getType().isValid(e.be.getBlockState())) return null;
        BlockEntityRenderer r = OWN[e.kind];
        BlockEntityRenderState s = r.createRenderState();
        r.extractRenderState(e.be, s, partial, camera.pos, null);
        readCount++;
        return s;
    }

    /** Reads everything in the section again and compares it with what was kept. */
    private static void read(Site s) {
        s.changed = s.wants = s.glows = false;
        s.stale = true;
        for (Entry e : s.entries) {
            if (family(e.kind) == CHEST) e.partner = partner(e.be);
            BlockEntityRenderState now = state(e);
            e.moves = now != null && moves(e);
            if (now == null || e.moves) {
                e.wanted = null;
                e.never = false;
                e.since = tick;
                if (e.kept != null) forget(e);
                continue;
            }
            if (family(e.kind) == SIGN) {
                SignRenderState t = (SignRenderState) now;
                e.glows = glows(t.frontText) || glows(t.backText);
                s.glows |= e.glows;
            }
            if (e.kept != null && same(e, e.kept, now)) {
                e.wanted = null;
                continue;
            }
            if (e.wanted == null || !same(e, e.wanted, now)) {
                e.wanted = now;
                e.since = tick;
                e.never = false;
            }
            s.wants |= !e.never;
        }
    }

    private static void forget(Entry e) {
        e.kept = null;
        e.written++;
    }

    /** The other half of a large chest: its lid and light count too. */
    private static BlockEntity partner(BlockEntity be) {
        BlockState b = be.getBlockState();
        if (!(b.getBlock() instanceof ChestBlock) || b.getValue(ChestBlock.TYPE) == ChestType.SINGLE || be.getLevel() == null) return null;
        return be.getLevel().getBlockEntity(be.getBlockPos().relative(ChestBlock.getConnectedDirection(b)));
    }

    /** Text that shines has an outline when one is near: the only thing here that depends on where one stands. */
    private static boolean glows(SignText t) {
        return t != null && t.hasGlowingText() && t.getColor() != DyeColor.BLACK;
    }

    private static boolean outline(Entry e) {
        return scoping || eye != null && eye.distanceToSqr(e.x, e.y, e.z) < 256;
    }

    private static void glow(Site s) {
        for (Entry e : s.entries) {
            if (!e.glows || e.moves) continue;
            BlockEntityRenderState k = e.wanted != null ? e.wanted : e.kept;
            if (k instanceof SignRenderState t && t.drawOutline != outline(e)) {
                read(s);
                return;
            }
        }
    }

    private static void broken(Site s) {
        s.broken = false;
        for (Entry e : s.entries) {
            boolean b = breaking && level.destructionProgress().containsKey(e.be.getBlockPos().asLong());
            s.broken |= b;
            if (b != e.broken) {
                e.broken = b;
                s.stale = true;
            }
        }
    }

    /** Which of them are drawn from what was kept, and which are left to the game. */
    private static void rest(Site s) {
        s.stale = false;
        s.active = 0;
        for (Entry e : s.entries) {
            e.active = e.kept != null && e.wanted == null && !e.moves && !e.broken;
            if (e.active) s.active++;
        }
        if (s.active == 0) return;
        List<BlockEntity> out = new ArrayList<>(s.list.size() - s.active);
        int at = 0;
        for (BlockEntity be : s.list) {
            if (at < s.entries.length && s.entries[at].be == be) {
                if (s.entries[at++].active) continue;
            }
            out.add(be);
        }
        s.rest = out;
    }

    private static boolean same(Entry e, BlockEntityRenderState a, BlockEntityRenderState b) {
        if (a.lightCoords != b.lightCoords || a.blockEntityType != b.blockEntityType || !a.blockPos.equals(b.blockPos)) return false;
        return switch (family(e.kind)) {
            case CHEST -> a instanceof ChestRenderState x && b instanceof ChestRenderState y && x.type == y.type && x.open == y.open && x.facing == y.facing && x.material == y.material;
            case SHULKER -> a instanceof ShulkerBoxRenderState x && b instanceof ShulkerBoxRenderState y && x.direction == y.direction && x.color == y.color && x.progress == y.progress;
            case POT -> a instanceof DecoratedPotRenderState x && b instanceof DecoratedPotRenderState y && x.direction == y.direction && x.decorations.equals(y.decorations); // the wobble is over in both
            case SKULL -> a instanceof SkullBlockRenderState x && b instanceof SkullBlockRenderState y && x.animationProgress == y.animationProgress && x.transformation == y.transformation && x.skullType == y.skullType && x.renderType == y.renderType;
            case BELL -> a instanceof BellRenderState x && b instanceof BellRenderState y && x.shakeDirection == null && y.shakeDirection == null; // the time only counts while it swings
            case SIGN -> a instanceof SignRenderState x && b instanceof SignRenderState y && Objects.equals(x.frontText, y.frontText) && Objects.equals(x.backText, y.backText) && x.textLineHeight == y.textLineHeight
                    && x.maxTextLineWidth == y.maxTextLineWidth && x.isTextFilteringEnabled == y.isTextFilteringEnabled && x.transformations == y.transformations && (!e.glows || x.drawOutline == y.drawOutline);
            case LECTERN -> a instanceof LecternRenderState x && b instanceof LecternRenderState y && x.hasBook == y.hasBook && x.yRot == y.yRot;
            default -> false;
        };
    }

    // ---------------------------------------------------------------- one frame, what to draw

    /** What the drawing half does for one frame. */
    public static final class Frame {
        final List<Upload> uploads = new ArrayList<>();
        final List<Heap> gone = new ArrayList<>();
        final List<Draw> draws = new ArrayList<>();
        double x, y, z;
    }

    private record Upload(Heap heap, int first, int count, int room, long bytes, int size) {
    }

    private record Draw(Heap heap, int[] runs, int count) {
    }

    private static Frame frame() {
        if (frame == null) frame = new Frame();
        return frame;
    }

    /** After the last block entity of a frame. */
    public static void finish(LevelRenderState state) {
        if (on) {
            try {
                Frame f = frame();
                f.draws.clear();
                f.x = cx;
                f.y = cy;
                f.z = cz;
                collect(f);
                state.lastEntityRenderStateCount += framesDrawn;
                frameSum += framesDrawn;
                if (!WANTING.isEmpty()) write();
                frames++;
            } catch (Throwable t) {
                Guard.fail(Feature.REPLAY_BE, t);
            }
        }
        if (!on && frame != null) frame.draws.clear();
        state.antimatter$resting = frame;
        frame = null;
        DRAWN.clear();
        WANTING.clear();
        eye = pointedAt = null;
    }

    private static final List<Heap> USED = new ArrayList<>();

    private static void collect(Frame f) {
        for (int i = 0, n = DRAWN.size(); i < n; i++) {
            Site s = DRAWN.get(i);
            restSum += s.rest.size();
            // The game draws them up to 64 blocks away.
            double nx = Math.max(0, Math.max(s.x0 - cx, cx - s.x1)), ny = Math.max(0, Math.max(s.y0 - cy, cy - s.y1)), nz = Math.max(0, Math.max(s.z0 - cz, cz - s.z1));
            if (nx * nx + ny * ny + nz * nz >= 4096) continue;
            double fx = Math.max(cx - s.x0, s.x1 - cx), fy = Math.max(cy - s.y0, s.y1 - cy), fz = Math.max(cz - s.z0, s.z1 - cz);
            boolean near = fx * fx + fy * fy + fz * fz < 4095.9, all = near && s.active == s.entries.length;
            drawnSum += s.active;
            for (Piece p : s.pieces) {
                Heap h = p.heap;
                if (h.runCount == 0) USED.add(h);
                if (all && p.full && whole(p)) {
                    h.run(p.first, p.count);
                    continue;
                }
                for (int k = 0; k < p.of.length; k++) {
                    Entry e = p.of[k];
                    if (!e.active || e.written != p.written[k]) continue;
                    if (!near) {
                        double dx = e.x - cx, dy = e.y - cy, dz = e.z - cz;
                        if (!(dx * dx + dy * dy + dz * dz < 4096)) continue;
                    }
                    h.run(p.first + p.from[k], p.to[k] - p.from[k]);
                }
            }
        }
        for (Heap h : USED) {
            if (h.runCount > 0) {
                int[] r = merged(h);
                f.draws.add(new Draw(h, r, r.length / 2));
                runSum += r.length / 2;
            }
            h.runCount = 0;
        }
    }

    private static boolean whole(Piece p) {
        for (int k = 0; k < p.of.length; k++) if (p.of[k].written != p.written[k]) return false;
        return true;
    }

    private static long[] order = new long[64];

    /** Stretches next to each other become one draw. */
    private static int[] merged(Heap h) {
        int n = h.runCount;
        if (order.length < n) order = new long[n * 2];
        for (int i = 0; i < n; i++) order[i] = (long) h.runs[i * 2] << 32 | h.runs[i * 2 + 1];
        Arrays.sort(order, 0, n);
        int out = 0;
        for (int i = 1; i < n; i++) {
            if ((order[out] >> 32) + (int) order[out] == order[i] >> 32) order[out] += (int) order[i];
            else order[++out] = order[i];
        }
        int[] r = new int[(out + 1) * 2];
        for (int i = 0; i <= out; i++) {
            r[i * 2] = (int) (order[i] >> 32);
            r[i * 2 + 1] = (int) order[i];
        }
        return r;
    }

    // ---------------------------------------------------------------- writing new vertices

    private static final PoseStack POSES = new PoseStack();
    private static final Scribe SCRIBE = new Scribe();

    private static void write() {
        long end = System.nanoTime() + BUDGET;
        for (Site s : WANTING) {
            write(s, end);
            if (System.nanoTime() >= end) return;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void write(Site s, long end) {
        int rx = SectionPos.sectionToBlockCoord(SectionPos.x(s.node)) >> REGION << REGION, ry = SectionPos.sectionToBlockCoord(SectionPos.y(s.node)) >> REGION << REGION, rz = SectionPos.sectionToBlockCoord(SectionPos.z(s.node)) >> REGION << REGION;
        // Many small pieces: everything of the section once more, in one.
        boolean anew = s.pieces.size() > 24;
        s.wants = false;
        int done = 0;
        for (Entry e : s.entries) {
            boolean hangs = e.frame != null, waits = hangs ? e.wantedFrame != null : e.wanted != null;
            if (!waits) {
                if (!anew || (hangs ? e.keptFrame == null : !e.active)) continue;
            } else if (e.never) {
                continue;
            } else if (e.written > 0 && tick - e.since < STILL || !anew && (done & 7) == 7 && System.nanoTime() >= end) {
                s.wants = true;
                continue;
            }
            SCRIBE.begin(e);
            POSES.pushPose();
            try {
                if (hangs) {
                    ItemFrameRenderState from = waits ? e.wantedFrame : e.keptFrame;
                    Vec3 off = ownFrames.getRenderOffset(from);
                    POSES.translate(from.x - rx + off.x, from.y - ry + off.y, from.z - rz + off.z);
                    ownFrames.submit(from, POSES, SCRIBE, camera);
                } else {
                    BlockPos p = e.be.getBlockPos();
                    POSES.translate((double) (p.getX() - rx), (double) (p.getY() - ry), (double) (p.getZ() - rz));
                    ((BlockEntityRenderer) OWN[e.kind]).submit(waits ? e.wanted : e.kept, POSES, SCRIBE, camera);
                }
            } finally {
                POSES.popPose();
            }
            done++;
            if (!SCRIBE.end()) {
                e.never = true;
                continue;
            }
            if (hangs) {
                if (waits) {
                    e.keptFrame = e.wantedFrame;
                    e.model = e.wantedModel;
                }
                e.wantedFrame = null;
                e.heaps = new Heap[0];
                e.stretches = new int[0];
            } else {
                if (waits) e.kept = e.wanted;
                e.wanted = null;
            }
            e.written++;
            writtenCount++;
        }
        if (done == 0) return;
        Frame f = frame();
        for (Scribe.Sheet t : SCRIBE.sheets()) {
            int n = t.vertices();
            if (n > 0 && t.count > 0) {
                Heap h = heap(t.type, rx, ry, rz);
                int first = h.take(n), size = n * t.type.format().getVertexSize();
                long copy = MemoryUtil.nmemAllocChecked(size);
                t.copyTo(copy, size);
                f.uploads.add(new Upload(h, first, n, h.size, copy, size));
                for (int i = 0; i < t.count; i++) {
                    Entry e = t.of[i];
                    if (e.frame == null) continue;
                    int k = e.heaps.length;
                    e.heaps = Arrays.copyOf(e.heaps, k + 1);
                    e.heaps[k] = h;
                    e.stretches = Arrays.copyOf(e.stretches, k * 2 + 2);
                    e.stretches[k * 2] = first + t.from[i];
                    e.stretches[k * 2 + 1] = t.to[i] - t.from[i];
                }
                s.pieces.add(new Piece(h, first, n, Arrays.copyOf(t.of, t.count), Arrays.copyOf(t.from, t.count), Arrays.copyOf(t.to, t.count)));
            }
            t.clear();
        }
        TIDY.add(s); // this frame still draws the old ones
        s.stale = true; // from the next frame on
    }

    private static Heap heap(RenderType type, int rx, int ry, int rz) {
        List<Heap> l = HEAPS.computeIfAbsent(type, k -> new ArrayList<>());
        for (Heap h : l) if (h.rx == rx && h.ry == ry && h.rz == rz) return h;
        Heap h = new Heap(type, rx, ry, rz);
        l.add(h);
        return h;
    }

    /** Gives back the room of pieces nobody needs any more. */
    private static void tidy(Site s) {
        s.pieces.removeIf(p -> {
            if (!p.dead()) return false;
            give(p);
            return true;
        });
    }

    private static void give(Piece p) {
        p.heap.give(p.first, p.count);
        if (p.heap.live > 0) return;
        List<Heap> l = HEAPS.get(p.heap.type);
        if (l != null) {
            l.remove(p.heap);
            if (l.isEmpty()) HEAPS.remove(p.heap.type);
        }
        frame().gone.add(p.heap);
    }

    /** Sections that were not in view for a while. */
    private static void forget() {
        for (var all : List.of(SITES, FRAMES)) all.values().removeIf(s -> {
            if (tick - s.seen < FORGET) return false;
            close(s);
            return true;
        });
    }

    private static void close(Site s) {
        s.pieces.forEach(Resting::give);
        for (Entry e : s.entries) {
            e.site = null;
            if (e.frame != null && e.frame.antimatter$rest == e) e.frame.antimatter$rest = null;
        }
    }

    private static void clear() {
        if (SITES.isEmpty() && FRAMES.isEmpty()) return;
        SITES.values().forEach(Resting::close);
        FRAMES.values().forEach(Resting::close);
        SITES.clear();
        FRAMES.clear();
        HEAPS.clear();
        FROM_ELSEWHERE.clear();
    }

    // ---------------------------------------------------------------- our own renderers

    private static void renew(Minecraft mc) {
        stale = false;
        game = mc.getBlockEntityRenderDispatcher();
        BlockEntityRenderDispatcher g = game;
        var c = new BlockEntityRendererProvider.Context(g, g.blockModelResolver, g.itemModelResolver, g.entityRenderer, g.entityModelSet.get(), g.font, g.sprites, g.playerSkinRenderCache);
        // What the way through the game consists of, for all kinds.
        // Next to other mods the same rule as for the crowd: closed until it is proven there, then only what consists of the game's own classes.
        if (Company.GUESTS) Company.look();
        String way = Company.CLOSED ? "not proven next to other mods yet" : Company.blocks;
        if (way == null) way = foreign("net.minecraft.client.renderer.blockentity.BlockEntityRenderer", "net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState", "net.minecraft.client.renderer.feature.ModelFeatureRenderer", "net.minecraft.client.model.Model");
        if (way == null) way = ForeignPatches.touching("net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher", "tryExtractRenderState");
        if (way == null) way = ForeignPatches.touching("net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher", "submit");
        if (way == null) way = ForeignPatches.touching("net.minecraft.client.renderer.LevelRenderer", "submitBlockEntities");
        if (way == null) way = ForeignPatches.touching("net.minecraft.client.renderer.SubmitNodeCollection", "submitModel");
        if (way != null) Log.info("Resting block entities are left to the game: " + way);
        ownFrames = null;
        GUEST.clear();
        EntityRenderDispatcher d = mc.getEntityRenderDispatcher();
        String hangs = way == null && Company.GUESTS ? "other mods may draw into them" : way;
        if (hangs == null && !Shaders.itemOffset()) hangs = "the item shader of a resource pack";
        if (hangs == null) hangs = foreign("net.minecraft.client.renderer.entity.ItemFrameRenderer", "net.minecraft.client.renderer.entity.EntityRenderer", "net.minecraft.client.renderer.entity.EntityRenderDispatcher", "net.minecraft.client.renderer.feature.ItemFeatureRenderer", "net.minecraft.client.renderer.feature.BlockModelFeatureRenderer");
        if (hangs == null) hangs = ForeignPatches.touching("net.minecraft.client.renderer.LevelRenderer", "submitEntities");
        for (var type : List.of(EntityTypes.ITEM_FRAME, EntityTypes.GLOW_ITEM_FRAME)) if (hangs == null && !(d.renderers.get(type) != null && d.renderers.get(type).getClass() == ItemFrameRenderer.class)) hangs = "another renderer";
        if (hangs == null) ownFrames = new ItemFrameRenderer<>(new EntityRendererProvider.Context(d, d.blockModelResolver, d.itemModelResolver, d.mapRenderer, mc.getResourceManager(), d.entityModels.get(), d.equipmentAssets, d.atlasManager, d.font, d.playerSkinRenderCache, d.palettedTextures));
        else if (way == null) Log.info("Resting item frames are left to the game: " + hangs);
        for (int i = 0; i < OWN.length; i++) {
            OWN[i] = null;
            if (way != null) continue;
            String who = foreign(RENDERERS[i].getName());
            if (who == null && family(i) == SIGN) who = foreign("net.minecraft.client.renderer.blockentity.AbstractSignRenderer", "net.minecraft.client.renderer.feature.TextFeatureRenderer", "net.minecraft.world.level.block.entity.SignText");
            if (who != null) {
                Log.info("Resting block entities: " + RENDERERS[i].getSimpleName() + " is left to the game: " + who);
                continue;
            }
            OWN[i] = switch (i) {
                case 0 -> new ChestRenderer<>(c);
                case 1 -> new ShulkerBoxRenderer(c);
                case 2 -> new DecoratedPotRenderer(c);
                case 3 -> new SkullBlockRenderer(c);
                case 4 -> new BellRenderer(c);
                case 5 -> new StandingSignRenderer(c);
                case 6 -> new HangingSignRenderer(c);
                default -> new LecternRenderer(c);
            };
        }
    }

    private static String foreign(String... classes) {
        return ForeignPatches.on(classes);
    }

    // ---------------------------------------------------------------- drawing half

    public record Node(Frame frame) implements SubmitNode {
        @Override
        public FeatureRendererType<Node> featureType() {
            return TYPE;
        }
    }

    public static final FeatureRendererType<Node> TYPE = FeatureRendererType.create("Antimatter Resting");

    /** Where the game notes down its block entities. */
    public static void submit(LevelRenderState state, SubmitNodeStorage main) {
        Frame f = state.antimatter$resting;
        state.antimatter$resting = null;
        if (f == null) return;
        try {
            upload(f);
            if (!f.draws.isEmpty()) main.order(0).solid.submit(new Node(f));
        } catch (Throwable t) {
            Guard.fail(Feature.REPLAY_BE, t);
        }
    }

    private static void upload(Frame f) {
        if (!f.uploads.isEmpty()) {
            var encoder = RenderSystem.getDevice().createCommandEncoder();
            for (Upload u : f.uploads) {
                Heap h = u.heap;
                int vertex = h.type.format().getVertexSize();
                long need = (long) u.room * vertex;
                if (h.buffer == null || h.buffer.size() < need) {
                    GpuBuffer old = h.buffer;
                    h.buffer = RenderSystem.getDevice().createBuffer(() -> "Antimatter resting " + h.type, GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_COPY_SRC, Math.max(need + need / 2, 65536) / vertex * vertex);
                    if (old != null) {
                        encoder.copyToBuffer(old.slice(), h.buffer.slice(0, old.size()));
                        old.close();
                    }
                }
                encoder.writeToBuffer(h.buffer.slice((long) u.first * vertex, u.size), MemoryUtil.memByteBuffer(u.bytes, u.size));
                MemoryUtil.nmemFree(u.bytes);
                uploaded += u.size;
            }
            f.uploads.clear();
        }
        for (Heap h : f.gone) {
            if (h.buffer != null) h.buffer.close();
            h.buffer = null;
        }
        f.gone.clear();
    }

    /** How the game draws a {@link Node}. */
    public static final class Drawer implements FeatureRenderer<Node> {
        private record Ready(Draw draw, PreparedRenderType type, GpuBufferSlice transform) {
        }

        private final List<List<Ready>> groups = new ArrayList<>();

        @Override
        public void prepareGroup(FeatureFrameContext context, List<Node> nodes, boolean ordered) {
            List<Ready> out = new ArrayList<>();
            Map<RenderType, PreparedRenderType> types = new IdentityHashMap<>();
            for (Node n : nodes) {
                Frame f = n.frame;
                for (Draw d : f.draws) {
                    if (d.heap.buffer == null) continue;
                    RenderType t = d.heap.type;
                    Matrix4f view = RenderSystem.getModelViewMatrixCopy();
                    var layering = t.state.layeringTransform.getModifier();
                    if (layering != null) layering.accept(view);
                    GpuBufferSlice at = RenderSystem.getDynamicUniforms().writeTransform(view, new Vector4f(1, 1, 1, 1),
                            new Vector3f((float) (d.heap.rx - f.x), (float) (d.heap.ry - f.y), (float) (d.heap.rz - f.z)), t.state.textureTransform.createMatrix());
                    out.add(new Ready(d, types.computeIfAbsent(t, RenderType::prepare), at));
                    int most = 0;
                    for (int i = 0; i < d.count; i++) most = Math.max(most, d.runs[i * 2 + 1]);
                    RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).getBuffer(most / 4 * 6);
                }
            }
            groups.add(out);
        }

        @Override
        public void executeGroup(FeatureFrameContext context, OitStage stage, RenderPass pass, int group, List<Node> nodes, boolean ordered) {
            var quads = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
            for (Ready r : groups.get(group)) {
                RenderPipeline pipeline = stage == null ? r.type.pipeline() : r.type.oitPipelineSet() == null ? null : r.type.oitPipelineSet().getPipeline(stage);
                if (pipeline == null) continue;
                pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
                RenderSystem.bindDefaultUniforms(pass);
                for (PreparedRenderType.Texture x : r.type.textures()) pass.setUniform(x.name(), x.textureView(), x.sampler());
                pass.setUniform("DynamicTransforms", r.transform);
                pass.setVertexBuffer(0, r.draw.heap.buffer.slice());
                pass.setIndexBuffer(quads.getBuffer(), quads.type());
                int[] runs = r.draw.runs;
                for (int i = 0; i < r.draw.count; i++) pass.drawIndexed(runs[i * 2 + 1] / 4 * 6, 1, 0, runs[i * 2], 0);
            }
        }

        @Override
        public void finishExecute(FeatureFrameContext context) {
            groups.clear();
        }
    }

    public static String stats() {
        double f = Math.max(1, frames);
        int kept = 0, waiting = 0, heaps = 0;
        long bytes = 0;
        int hanging = 0;
        for (Site s : SITES.values()) for (Entry e : s.entries) {
            if (e.kept != null) kept++;
            if (e.wanted != null) waiting++;
        }
        for (Site s : FRAMES.values()) for (Entry e : s.entries) {
            if (e.keptFrame != null) hanging++;
            if (e.wantedFrame != null) waiting++;
        }
        for (List<Heap> l : HEAPS.values()) for (Heap h : l) {
            heaps++;
            bytes += (long) h.size * h.type.format().getVertexSize();
        }
        return String.format(Locale.ROOT, "Resting block entities: %s, %d and %d item frames kept in %d sections, %d waiting, %d KB in %d buffers; per frame %.0f and %.0f item frames drawn from there with %.1f draws, %.0f left to the game, %.2f read again; written %d (%d KB)",
                Feature.REPLAY_BE.on() ? Shaders.offsets() ? "on" : "off (shaders of a resource pack)" : "off", kept, hanging, SITES.size() + FRAMES.size(), waiting, bytes >> 10, heaps, drawnSum / f, frameSum / f, runSum / f, restSum / f, readCount / f, writtenCount, uploaded >> 10);
    }
}
