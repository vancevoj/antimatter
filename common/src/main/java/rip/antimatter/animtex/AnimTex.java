package rip.antimatter.animtex;

import com.mojang.blaze3d.platform.NativeImage;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;
import rip.antimatter.probe.Watch;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Animated block textures upload only for sprites a visible terrain section needs ({@code render.animTex}).
 *
 * <p>Vanilla uploads every animated sprite of the block atlas (water, lava, fire, portal, sea lantern, magma, kelp,
 * sculk, command blocks and every modded animation) on every frame change, 20 times a second, whether anything
 * shows it or not; interpolated sprites upload every tick. Here the animation itself always advances exactly as in
 * vanilla (same ticker, same timing), only the GL upload is held back for a sprite no visible section needs, and the
 * newest held-back upload is replayed before the sprite is next drawn. The texture a draw samples is therefore always
 * the one vanilla would show.
 *
 * <p>The rule that keeps it exact: a sprite may skip only while every use of it ever seen came from a terrain
 * section compile (the section records the sprites its mesh holds, the frame marks the sprites of the sections it
 * draws, before the first terrain draw). Any other read of its UVs or of its quads' vertex data (items, entities,
 * block entities, particles, GUI, fluids in tanks, other mods' caches, on any thread) makes it animate as vanilla for
 * the rest of the session, after replaying a held-back upload at once (render thread) or at the next frame start
 * (other threads). A frame whose terrain we cannot see (no visible section list, or a visible section our hooks did
 * not compile, as with a replaced terrain renderer) stops all skipping for two ticks.
 */
public final class AnimTex {
    private static final ThreadLocal<Collector> COLLECTOR = ThreadLocal.withInitial(Collector::new);
    private static final boolean MENU = Feature.MENU_ANIMATIONS.on();
    private static boolean menuCycle;
    private static boolean menuDebt;
    private static boolean knownTerrain;
    private static List<SpriteState> states = List.of();
    private static TextureAtlas blocks;
    private static int tick;
    private static volatile int lastUnknownTick = Integer.MIN_VALUE / 2;
    /** In a world, hold only with recent evidence of a tracked terrain pass. */
    private static int lastMarkedTick = Integer.MIN_VALUE / 2;
    private static boolean inCycle;
    private static boolean replaying;
    private static volatile boolean pendingCatchUp;
    private static int pass;
    private static int markedPass = -1;
    private static Thread renderThread;

    // stats
    private static long uploadsDone;
    private static long uploadsHeld;
    private static long catchUps;
    private static long unknownFrames;
    private static long menuHolds;
    private static boolean counting;

    static final class Collector {
        private static final SpriteState[] EMPTY = new SpriteState[0];
        private SpriteState[] items = new SpriteState[8];
        private int n;
        private int baking;
        private boolean active;
        private SpriteState[] completed;

        boolean begin() {
            if (active) {
                return false;
            }
            active = true;
            completed = null;
            return true;
        }

        void end() {
            active = false;
            completed = n == 0 ? EMPTY : Arrays.copyOf(items, n);
            Arrays.fill(items, 0, n, null);
            n = 0;
        }

        SpriteState[] take() {
            SpriteState[] result = completed;
            completed = null;
            return result;
        }

        void add(SpriteState s) {
            for (int i = 0; i < n; i++) {
                if (items[i] == s) {
                    return;
                }
            }
            if (n == items.length) {
                items = Arrays.copyOf(items, n * 2);
            }
            items[n++] = s;
        }
    }

    private AnimTex() {
    }

    // ---- atlas setup ----

    private static final java.lang.reflect.Field ANIMATED;

    static {
        java.lang.reflect.Field f = null;
        try {
            f = SpriteContents.class.getDeclaredField("animatedTexture");
            f.setAccessible(true);
        } catch (Throwable t) {
            Log.warn("Animated textures: cannot read SpriteContents.animatedTexture, states start at upload: " + t);
        }
        ANIMATED = f;
    }

    /**
     * A block atlas sprite was created (at stitch, before models bake): an animated one gets its state now, so every
     * use from here on counts, including uses during the resource reload (a mod that caches UVs or quad data at load
     * time makes the sprite animate as vanilla). Vanilla's own quad baking ({@code FaceBakery}) is not a use: the
     * quads it makes are caught when they are emitted.
     */
    public static void spriteCreated(TextureAtlasSprite sprite, net.minecraft.resources.ResourceLocation atlas, SpriteContents contents) {
        try {
            if (ANIMATED == null || !TextureAtlas.LOCATION_BLOCKS.equals(atlas) || ANIMATED.get(contents) == null) {
                return;
            }
            SpriteState st = ((SpriteSlot) (Object) contents).antimatter$anim();
            if (st == null) {
                st = new SpriteState(contents, tick);
                ((SpriteSlot) (Object) contents).antimatter$setAnim(st);
            }
            ((SpriteSlot) sprite).antimatter$setAnim(st);
        } catch (Throwable t) {
            Guard.fail(Feature.ANIM_TEX, t);
        }
    }

    /** {@code FaceBakery.bakeQuad} brackets (any thread): sprite reads inside build quads, they are not draws. */
    public static void baking(boolean begin) {
        COLLECTOR.get().baking += begin ? 1 : -1;
    }

    /** Old quads may outlive their atlas. Drop debt before the images and tickers they refer to are closed. */
    public static void atlasCleared(TextureAtlas atlas) {
        if (atlas == blocks) {
            for (SpriteState old : states) {
                old.retire();
            }
            states = List.of();
            blocks = null;
            menuDebt = false;
            resetVisibility();
        }
    }

    /** {@code TextureAtlas.upload} RETURN: the states of the block atlas's animated sprites go live. */
    public static void atlasUploaded(TextureAtlas atlas, java.util.Collection<TextureAtlasSprite> animated) {
        if (!TextureAtlas.LOCATION_BLOCKS.equals(atlas.location())) {
            return;
        }
        try {
            renderThread = Thread.currentThread();
            if (blocks != null) {
                atlasCleared(blocks);
            }
            resetVisibility();
            // Another mod has its own way of uploading animated pictures (Kerria). One that is held back is missing in its books, and after that every picture is read from the wrong
            // place, new letters in menus too.
            // written out in full: the build translates whole names for Fabric, not pieces of them
            String counted = rip.antimatter.fx.Foreign.touchingAny(java.util.Set.of(), "net.minecraft.client.renderer.texture.SpriteContents$AnimatedTexture",
                    "net.minecraft.client.renderer.texture.SpriteContents$InterpolationData", "net.minecraft.client.renderer.texture.SpriteContents$Ticker");
            if (counted == null) counted = rip.antimatter.fx.Foreign.touchingAny(java.util.Set.of("upload", "_upload"), "com.mojang.blaze3d.platform.NativeImage");
            if (counted != null) {
                Guard.disable(Feature.ANIM_TEX, "another mod changes how animated textures are uploaded (" + counted + ")");
                return;
            }
            List<SpriteState> list = new ArrayList<>();
            for (TextureAtlasSprite sp : animated) {
                SpriteContents c = sp.contents();
                SpriteState st = ((SpriteSlot) sp).antimatter$anim();
                boolean trackedAtStitch = st != null;
                if (st == null) {
                    st = new SpriteState(c, tick);
                    ((SpriteSlot) sp).antimatter$setAnim(st);
                    ((SpriteSlot) (Object) c).antimatter$setAnim(st);
                }
                st.lastUsedTick = tick;
                st.menuEligible = MENU && trackedAtStitch && atlas.getClass() == TextureAtlas.class
                        && sp.getClass() == TextureAtlasSprite.class && c.getClass() == SpriteContents.class;
                list.add(st);
            }
            blocks = atlas;
            states = List.copyOf(list);
            Log.info("Animated textures: " + states.size() + " animated sprites in the block atlas tracked, "
                    + states.stream().filter(x -> x.sticky).count() + " already used outside terrain during loading");
        } catch (Throwable t) {
            Guard.fail(Feature.ANIM_TEX, t);
        }
    }

    // ---- uses ----

    static void touched(SpriteState s) {
        Collector c = COLLECTOR.get();
        if (c.active) {
            c.add(s);
            return;
        }
        if (c.baking > 0) {
            return;
        }
        if (immediate > 0 && Thread.currentThread() == renderThread) {
            // written into the frame's own buffers: drawn this frame; replay an owed upload before that draw
            s.lastUsedTick = tick;
            catchUp(s);
            return;
        }
        s.sticky = true;
        if (Thread.currentThread() == renderThread) {
            catchUp(s);
        } else {
            pendingCatchUp = true;
        }
    }

    /** A worker's first use and a draw on the render thread may fall in the same frame. */
    static void stickyRead(SpriteState s) {
        if (Thread.currentThread() == renderThread && s.dirty) {
            catchUp(s);
        }
    }

    private static int immediate;
    private static java.util.Set<Object> frameBuffers;
    private static Object frameSource;

    /**
     * {@code ItemRenderer.renderQuadList} into the main buffer source's own memory (render thread): sprite reads inside
     * are uses for this frame only. Anything else (a wrapper consumer, a mod's buffer, a cache) stays a permanent use.
     */
    private static final boolean[] IMMEDIATE_STACK = new boolean[16];
    private static int immediateDepth;

    /** HEAD of the bracket: pushes whether this call writes into the frame's own memory. */
    public static void beginImmediate(com.mojang.blaze3d.vertex.VertexConsumer vc) {
        if (Thread.currentThread() != renderThread) {
            return;
        }
        boolean frame = frameBuffer(vc);
        if (immediateDepth < IMMEDIATE_STACK.length) {
            IMMEDIATE_STACK[immediateDepth] = frame;
        }
        immediateDepth++;
        if (frame) {
            immediate++;
        }
    }

    /** RETURN of the bracket. */
    public static void endImmediate() {
        if (Thread.currentThread() != renderThread || immediateDepth == 0) {
            return;
        }
        immediateDepth--;
        if (immediateDepth < IMMEDIATE_STACK.length && IMMEDIATE_STACK[immediateDepth]) {
            immediate--;
        }
    }

    private static boolean frameBuffer(com.mojang.blaze3d.vertex.VertexConsumer vc) {
        if (vc.getClass() != com.mojang.blaze3d.vertex.BufferBuilder.class) {
            return false;
        }
        try {
            var src = net.minecraft.client.Minecraft.getInstance().renderBuffers().bufferSource();
            if (src != frameSource || frameBuffers == null) {
                var acc = (rip.antimatter.mixin.animtex.BufferSourceAnimAccess) src;
                java.util.Set<Object> set = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
                set.add(acc.antimatter$aShared());
                set.addAll(acc.antimatter$aFixed().values());
                frameBuffers = set;
                frameSource = src;
            }
            return frameBuffers.contains(((rip.antimatter.mixin.animtex.BufferBuilderAnimAccess) vc).antimatter$aBuffer());
        } catch (Throwable t) {
            return false;
        }
    }

    /** {@code SectionCompiler.compile}: the sprites touched while it runs belong to this section's mesh. True if outermost. */
    public static boolean beginCompile() {
        return COLLECTOR.get().begin();
    }

    public static void endCompile(boolean outermost) {
        if (outermost) {
            COLLECTOR.get().end();
        }
    }

    /** What the last compile of this thread touched, for a mesh that is no section of the game ({@code LandFocus}). Null: it never ran. */
    public static SpriteState[] collected() {
        return COLLECTOR.get().take();
    }

    /** Such a mesh is drawn in this frame: what moves in it moves. The thread that draws, before the draw. */
    public static void seen(List<SpriteState> sprites) {
        replayBatch(sprites, Replay.VISIBLE);
    }

    /** Before uploads can start, cover both the old and new mesh. A cancelled rebuild can still upload a layer. */
    public static void attach(SectionRenderDispatcher.RenderSection section) {
        SpriteState[] add = COLLECTOR.get().take();
        if (add == null) {
            return; // the empty-region path has no compile. Do not certify an unseen mesh.
        }
        SectionSprites ss = (SectionSprites) section;
        synchronized (ss) {
            SpriteState[] old = ss.antimatter$sprites();
            SpriteState[] merged = merge(old, add);
            if (merged != old) {
                ss.antimatter$setSprites(merged);
                if (merged.length != 0) {
                    published();
                }
            }
        }
    }

    /** Arrays are already unique. A rebuild with no new sprites keeps its old immutable array. */
    static SpriteState[] merge(SpriteState[] old, SpriteState[] add) {
        if (old == null || old.length == 0) {
            return add;
        }
        SpriteState[] merged = old;
        int n = old.length;
        outer:
        for (SpriteState s : add) {
            for (SpriteState previous : old) {
                if (previous == s) {
                    continue outer;
                }
            }
            if (merged == old) {
                merged = Arrays.copyOf(old, old.length + add.length);
            }
            merged[n++] = s;
        }
        return n == merged.length ? merged : Arrays.copyOf(merged, n);
    }

    // ---- frames ----

    public static void newPass() {
        pass++;
        immediate = 0; // a throw inside an item bracket never leaks into the next frame
        immediateDepth = 0;
    }

    /** Updated after the new sprite array or mesh is visible, including on worker threads. */
    private static final AtomicLong CHANGES = new AtomicLong();
    private static final VisibleSprites VISIBLE = new VisibleSprites();
    private static int walkedTick;
    public static long quickWalks;

    public static void published() {
        CHANGES.incrementAndGet();
    }

    private static void resetVisibility() {
        VISIBLE.clear();
        markedPass = pass - 1;
        lastMarkedTick = tick - 2;
    }

    /** A world change ends any menu-only hold, even with a replacement renderer that never draws terrain here. */
    public static void levelChanged() {
        resetVisibility();
        if (menuDebt) {
            menuDebt = false;
            try {
                replayBatch(states, Replay.ALL);
            } catch (Throwable t) {
                Guard.fail(Feature.ANIM_TEX, t);
            }
        }
    }

    /** A worker may start caching a sprite in a menu, when there will be no terrain pass. */
    public static void menuFrame() {
        if (MENU && menuDebt && pendingCatchUp) {
            try {
                catchUpPending();
            } catch (Throwable t) {
                Guard.fail(Feature.ANIM_TEX, t);
            }
        }
    }

    private static void catchUpPending() {
        pendingCatchUp = false;
        replayBatch(states, Replay.STICKY);
    }

    /** First terrain layer of a world pass. Resolve each distinct sprite once, before the draw. */
    public static void markVisible(ObjectArrayList<SectionRenderDispatcher.RenderSection> visible) {
        if (markedPass == pass) {
            return;
        }
        markedPass = pass;
        lastMarkedTick = tick;
        try {
            if (pendingCatchUp) {
                catchUpPending();
            }
            int t = tick;
            if (lastUnknownTick == t) {
                return; // the fallback already flushed this tick, and no new holds are possible
            }
            long stamp = rip.antimatter.frame.VisibleSections.stamp(visible);
            long changes = CHANGES.get();
            boolean same = VISIBLE.matches(visible, stamp, changes);
            if (same && walkedTick == t) {
                return;
            }
            if (same) {
                if (counting) {
                    quickWalks++;
                }
            } else {
                VISIBLE.clear();
                if (visible == null || visible.isEmpty()) {
                    unknown(t);
                    return;
                }
                Object[] a = visible.elements();
                for (int i = 0, n = visible.size(); i < n; i++) {
                    var rs = (SectionRenderDispatcher.RenderSection) a[i];
                    SpriteState[] sp = ((SectionSprites) rs).antimatter$sprites();
                    if (sp == null) {
                        var cs = rs.getCompiled();
                        if (cs != SectionRenderDispatcher.CompiledSection.UNCOMPILED && cs != SectionRenderDispatcher.CompiledSection.EMPTY) {
                            unknown(t);
                            return;
                        }
                    } else {
                        for (SpriteState s : sp) {
                            VISIBLE.add(s);
                        }
                    }
                }
                VISIBLE.complete(visible, stamp, changes);
            }
            walkedTick = t;
            replayBatch(VISIBLE.sprites, Replay.VISIBLE);
        } catch (Throwable th) {
            VISIBLE.clear();
            Guard.fail(Feature.ANIM_TEX, th);
            replayBatch(states, Replay.ALL);
        }
    }

    private static void unknown(int t) {
        lastUnknownTick = t;
        VISIBLE.clear();
        if (counting) {
            unknownFrames++;
        }
        replayBatch(states, Replay.ALL);
    }

    private enum Replay { VISIBLE, STICKY, ALL }

    /** Bind only if at least one upload is due, and restore the previous binding even when an upload throws. */
    private static void replayBatch(List<SpriteState> sprites, Replay mode) {
        int previous = 0;
        boolean bound = false;
        try {
            for (int i = 0; i < sprites.size(); i++) {
                SpriteState s = sprites.get(i);
                if (mode == Replay.VISIBLE) {
                    s.lastUsedTick = tick;
                }
                if (s.dirty && (mode != Replay.STICKY || s.sticky)) {
                    if (!bound) {
                        previous = AnimTexGl.begin(blocks);
                        bound = true;
                    }
                    replayBound(s);
                }
            }
        } finally {
            if (bound) {
                AnimTexGl.end(previous);
            }
        }
    }

    // ---- ticks ----

    /** {@code TextureAtlas.cycleAnimationFrames} HEAD and RETURN. */
    public static void cycle(TextureAtlas atlas, boolean begin) {
        if (atlas != blocks) {
            return;
        }
        if (begin) {
            tick++;
            counting = Watch.on();
            menuCycle = MENU && Minecraft.getInstance().level == null;
            knownTerrain = !menuCycle && tick - lastUnknownTick >= 2 && tick - lastMarkedTick < 2;
            inCycle = true;
        } else {
            inCycle = false;
        }
    }

    /** {@code SpriteContents.upload} HEAD: true when this upload is held back (recorded, replayed before the next draw). */
    public static boolean hold(SpriteState s, int x, int y, int frameX, int frameY, NativeImage[] images) {
        if (!inCycle || replaying || s == null) {
            return false;
        }
        s.blendOwed = false; // this upload is newer than any skipped blend
        if (!Feature.ANIM_TEX.on() || !s.mayHold(tick, knownTerrain, menuCycle)) {
            if (counting) {
                uploadsDone++;
            }
            s.dirty = false;
            return false;
        }
        s.dirty = true;
        s.x = x;
        s.y = y;
        s.frameX = frameX;
        s.frameY = frameY;
        s.images = images;
        if (counting) {
            uploadsHeld++;
        }
        held();
        return true;
    }

    private static void catchUp(SpriteState s) {
        if (!s.dirty || blocks == null) {
            return;
        }
        try {
            int previous = AnimTexGl.begin(blocks);
            try {
                replayBound(s);
            } finally {
                AnimTexGl.end(previous);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.ANIM_TEX, t);
        }
    }

    private static void replayBound(SpriteState s) {
        // A mod can read a sprite while the atlas is ticking. That replay must pass through both hold hooks.
        boolean outer = replaying;
        replaying = true;
        s.dirty = false;
        try {
            AnimTexGl.replay(s);
            s.blendOwed = false;
            if (counting) {
                catchUps++;
            }
        } finally {
            replaying = outer;
        }
    }

    /**
     * Before the interpolation loop: true when the blend is skipped because its upload would be
     * held (the same rule as {@link #hold}); the replay blends for the ticker's state, which only ticks change.
     */
    public static boolean holdBlend(SpriteState s, int x, int y, Object interpolation, Object ticker) {
        if (!inCycle || replaying || s == null || !AnimTexGl.canBlend()) {
            return false;
        }
        if (!Feature.ANIM_TEX.on() || !s.mayHold(tick, knownTerrain, menuCycle)) {
            return false; // blended and uploaded as vanilla does (hold() sees the upload and lets it through)
        }
        s.dirty = true;
        s.blendOwed = true;
        s.x = x;
        s.y = y;
        s.interpolation = interpolation;
        s.ticker = ticker;
        if (counting) {
            blendsSkipped++;
        }
        held();
        return true;
    }

    private static void held() {
        if (menuCycle) {
            menuDebt = true;
            if (counting) {
                menuHolds++;
            }
        }
    }

    private static long blendsSkipped;

    public static String stats() {
        long sticky = states.stream().filter(s -> s.sticky).count();
        long idle = states.stream().filter(s -> s.dirty).count();
        return String.format(Locale.ROOT, "animated textures %s: %d sprites, %d animate always (used outside terrain), %d idle now; uploads done %d, held %d, replayed %d, blends skipped %d, frames without terrain info %d, distinct visible sprites %d, ticks reusing sprites %d, menu holds %d",
                Feature.ANIM_TEX.on() ? "on" : "off", states.size(), sticky, idle, uploadsDone, uploadsHeld, catchUps, blendsSkipped, unknownFrames, VISIBLE.sprites.size(), quickWalks, menuHolds);
    }
}
