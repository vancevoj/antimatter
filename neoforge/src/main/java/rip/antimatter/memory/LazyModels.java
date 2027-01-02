package rip.antimatter.memory;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Lazy model baking (mem.lazyModels).
 *
 * <p>Vanilla bakes every top level model of every mod in ModelBakery.bakeModels, then looks up a model for every block
 * state and every item. Here bakeModels only records the texture getter; the top level map becomes a {@link BakedMap}
 * that bakes a model the first time anything asks for it, with the same baker, the same model state and the same
 * texture getter vanilla uses, under one lock per bakery (vanilla's bakery caches are plain hash maps). Any use that
 * needs the whole map (size, iteration, views, equality) bakes everything left, in vanilla's order, and from then on the
 * map is a plain HashMap with the same content as vanilla's. The block state map and the item model map resolve
 * through it on first use and keep the answer, so the hot path is one concurrent map read.
 *
 * <p>Vanilla takes its block state and item snapshots after ModelEvent.ModifyBakingResult; a later change to the top
 * level map would not reach them. Here a change after that point first resolves every state and item still lazy, so
 * they keep the values vanilla would have.
 */
public final class LazyModels {
    private static final Logger BAKERY_LOG = LoggerFactory.getLogger(ModelBakery.class);
    private static final Logger MANAGER_LOG = LoggerFactory.getLogger(ModelManager.class);
    private static final AtomicLong LAZY_BAKED = new AtomicLong(), PREBAKED = new AtomicLong();
    private static final AtomicLong BAKE_NANOS = new AtomicLong();
    private static volatile Session current;
    private static volatile String fullBy = "";
    private static volatile String stepAside;
    /** Lazy bakes running on this thread collect missing textures here (vanilla collects them per loop). */
    private static final ThreadLocal<List<Material>> MISSING = new ThreadLocal<>();

    private LazyModels() {
    }

    /** Why lazy baking is off for this session, or null. Set once by the foreign mixin check. */
    public static void stepAside(String why) {
        if (stepAside == null) {
            stepAside = why;
            Guard.disable(Feature.MEM_LAZY_MODELS, "a mod hooks what it replaces: " + why);
        }
    }

    public static boolean usable() {
        if (!Feature.MEM_LAZY_MODELS.on()) {
            return false;
        }
        if (!scanned) {
            scanned = true;
            scanForeign();
        }
        return stepAside == null;
    }

    private static volatile boolean scanned;
    private static final String[] SCANNED = {"net.minecraft.client.resources.model.ModelBakery", "net.minecraft.client.resources.model.ModelManager",
            "net.neoforged.neoforge.client.model.RegistryAwareItemModelShaper", "net.minecraft.client.renderer.ItemModelShaper",
            "net.minecraft.client.renderer.block.BlockModelShaper"};

    /**
     * Lazy models replace three eager walks: the bake loop's iteration, loadModels' walk over every block state, and the
     * item shaper's rebuild. Mods' hooks anywhere else run as usual (code at the head or return of bakeModels, wraps
     * inside the loop body, which lazy bakes run per key). A foreign mixin that touches one of the replaced walks, or
     * overwrites a method around them, switches lazy models off for the session.
     */
    private static void scanForeign() {
        try {
            for (String target : SCANNED) {
                for (org.spongepowered.asm.mixin.extensibility.IMixinInfo mi : rip.antimatter.boot.MixinScan.mixinsOf(target)) {
                    if (mi.getClassName().matches("rip\\.antimatter\\.(?!shaders\\.).*")) {
                        continue;
                    }
                    org.objectweb.asm.tree.ClassNode cn = rip.antimatter.platform.Names.readable(mi.getClassName(), mi.getClassNode(0));
                    for (org.objectweb.asm.tree.MethodNode mn : cn.methods) {
                        List<org.objectweb.asm.tree.AnnotationNode> anns = new ArrayList<>();
                        if (mn.visibleAnnotations != null) {
                            anns.addAll(mn.visibleAnnotations);
                        }
                        if (mn.invisibleAnnotations != null) {
                            anns.addAll(mn.invisibleAnnotations);
                        }
                        for (org.objectweb.asm.tree.AnnotationNode an : anns) {
                            String hit = conflict(an, mn.name);
                            if (hit != null) {
                                stepAside("mixin " + mi.getClassName() + " (" + mi.getConfig().getName() + ") " + hit + " on " + target);
                                return;
                            }
                        }
                    }
                }
            }
        } catch (Throwable t) {
            stepAside("the mixin check failed: " + t);
        }
    }

    /** What in this annotation conflicts with lazy models, or null. */
    static String conflict(org.objectweb.asm.tree.AnnotationNode an, String handlerName) {
        List<String> methods = new ArrayList<>(), targets = new ArrayList<>();
        strings(an.values, "method", methods, targets);
        if (an.desc.equals("Lorg/spongepowered/asm/mixin/Overwrite;")) {
            for (String m : new String[]{"bakeModels", "loadModels", "rebuildCache", "replaceCache", "getItemModel", "getBlockModel"}) {
                if (handlerName.equals(m)) {
                    return "overwrites " + m;
                }
            }
            return null;
        }
        for (String m : methods) {
            if (m.startsWith("rebuildCache") || m.startsWith("replaceCache")) {
                return "hooks " + m;
            }
            if (m.startsWith("bakeModels")) {
                for (String t : targets) {
                    if (t.contains("forEach")) {
                        return "hooks the bake loop's iteration (" + m + " at " + t + ")";
                    }
                }
            }
            if (m.startsWith("loadModels")) {
                for (String t : targets) {
                    if (t.contains("iterator") || t.contains("ReloadState") || t.contains("stateToModelLocation") || t.contains("getPossibleStates")
                            || t.contains("IdentityHashMap")) {
                        return "hooks the block state walk (" + m + " at " + t + ")";
                    }
                }
            }
            if (m.startsWith("lambda$loadModels$") && m.contains("BlockState")) {
                return "hooks the block state walk (" + m + ")";
            }
        }
        return null;
    }

    /** Collects the "method" strings and every At "target" string of an annotation, nested ones included. */
    private static void strings(List<Object> values, String key, List<String> methods, List<String> targets) {
        if (values == null) {
            return;
        }
        for (int i = 0; i + 1 < values.size(); i += 2) {
            String name = (String) values.get(i);
            Object v = values.get(i + 1);
            collect(name, v, methods, targets);
        }
    }

    private static void collect(String name, Object v, List<String> methods, List<String> targets) {
        if (v instanceof String str) {
            if (name.equals("method")) {
                methods.add(str);
            } else if (name.equals("target")) {
                targets.add(str);
            }
        } else if (v instanceof List<?> l) {
            for (Object o : l) {
                collect(name, o, methods, targets);
            }
        } else if (v instanceof org.objectweb.asm.tree.AnnotationNode an) {
            strings(an.values, name, methods, targets);
        }
    }

    /**
     * Called instead of vanilla's bake loop ({@code topLevelModels.forEach(loop)}). {@code loop} is vanilla's own per-model
     * body (bake with a new baker, log a failure, put the result in the top level map), with every mod's mixin in it;
     * lazy bakes run it for one key at a time.
     */
    public static BakedMap begin(ModelBakery bakery, java.util.function.BiConsumer<? super ModelResourceLocation, ? super UnbakedModel> loop,
                                 Map<ModelResourceLocation, UnbakedModel> top) {
        Session s = new Session(bakery, loop, top);
        current = s;
        return s.map;
    }

    /**
     * Once the map is the bakery's top level map (the loop body puts its result there, and the map hands it back to
     * the bake that asked): the models that are not pure are baked now, at vanilla's moment.
     */
    public static void installed(BakedMap m) {
        m.session.bakeImpureNow();
    }

    private static final AtomicLong EAGER = new AtomicLong();

    private static volatile StateMap pendingStates;
    private static volatile boolean loaded;

    /** loadModels skipped its walk over every block state: the lazy state map takes its place. */
    public static void dispatchSkipped(BakedMap m) {
        StateMap sm = new StateMap(m, m.get(ModelBakery.MISSING_MODEL_VARIANT));
        m.session.states = sm;
        m.session.freeze();
        pendingStates = sm;
    }

    public static Map<BlockState, BakedModel> takeStateMap() {
        StateMap sm = pendingStates;
        pendingStates = null;
        return sm;
    }

    /** The lazy item snapshot for this reload's model map, or null when the map is not lazy. */
    public static ItemSnapshot itemSnapshot(ModelManager manager, Map<Item, ModelResourceLocation> locations) {
        Map<ModelResourceLocation, BakedModel> reg = ((rip.antimatter.mixin.memlazy.ModelManagerLazyAccess) manager).antimatter$registry();
        if (!(reg instanceof BakedMap bm) || !Feature.MEM_LAZY_MODELS.on()) {
            return null;
        }
        ItemSnapshot snap = new ItemSnapshot(locations, bm, manager.getMissingModel());
        bm.session.addItems(snap);
        itemsNow = snap;
        if (loaded) {
            prebakeAsync();
        }
        return snap;
    }

    /** Loading is over (title screen or world): start the background pass. */
    public static void loadDone() {
        loaded = true;
        prebakeAsync();
    }

    public static void logLoaded() {
        if (current != null || stepAside != null) {
            Log.info(line() + " (when loading was done)");
        }
    }

    public static String line() {
        Session s = current;
        return String.format(Locale.ROOT, "Lazy models: %s, %d of %d baked (%d at vanilla's moment for custom loaders, %d on demand, %d in the background, %.0f ms baking)%s",
                stepAside != null ? "off (" + stepAside + ")" : s == null ? "not used" : s.map.full ? "full map asked" : "lazy",
                s == null ? 0 : s.map.bakedCount(), s == null ? 0 : s.top.size(), EAGER.get(), LAZY_BAKED.get() - EAGER.get(), PREBAKED.get(),
                BAKE_NANOS.get() / 1e6, fullBy.isEmpty() ? "" : ", full map asked by " + fullBy) + "; " + RenderBakes.line();
    }

    /** Background bake of what is likely needed, after loading. Policy from Config.memLazyPrebake. */
    public static void prebakeAsync() {
        Session s = current;
        String policy = Config.memLazyPrebake;
        if (s == null || s.map.full || "none".equals(policy) || s.prebakeStarted) {
            return;
        }
        s.prebakeStarted = true;
        Thread t = new Thread(() -> {
            long t0 = System.nanoTime();
            int n = 0;
            try {
                if (s.states != null) {
                    for (Block b : BuiltInRegistries.BLOCK) {
                        for (BlockState st : b.getStateDefinition().getPossibleStates()) {
                            if (current != s) {
                                return;
                            }
                            if (s.states.resolved.get(st) == null) {
                                s.states.get(st);
                                n++;
                            }
                        }
                    }
                }
                if ("all".equals(policy)) {
                    for (ModelResourceLocation k : s.top.keySet().toArray(new ModelResourceLocation[0])) {
                        if (current != s || s.map.full) {
                            break;
                        }
                        s.map.get(k);
                        n++;
                    }
                }
                Log.info(String.format(Locale.ROOT, "Lazy models: background pass (%s) looked up %d models in %.0f ms; %s", policy, n,
                        (System.nanoTime() - t0) / 1e6, line()));
            } catch (Throwable e) {
                Guard.fail(Feature.MEM_LAZY_MODELS, e);
            }
        }, "Antimatter model prebake");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** Bakes the render thread had to wait for after loading (the possible hitches): count, total and longest. */
    static final class RenderBakes {
        static final AtomicLong COUNT = new AtomicLong(), NANOS = new AtomicLong(), MAX = new AtomicLong();

        static void note(long ns) {
            COUNT.incrementAndGet();
            NANOS.addAndGet(ns);
            MAX.accumulateAndGet(ns, Math::max);
        }

        static String line() {
            long n = COUNT.get();
            return String.format(Locale.ROOT, "render thread waited for %d bakes after loading (%.1f ms in all, longest %.2f ms)", n, NANOS.get() / 1e6, MAX.get() / 1e6);
        }
    }

    static final String PREPARE_THREAD = "Antimatter model prepare";
    private static final java.util.concurrent.LinkedBlockingQueue<Object> PREPARE = new java.util.concurrent.LinkedBlockingQueue<>(1 << 16);
    private static volatile Thread preparer;
    private static volatile ItemSnapshot itemsNow;

    /**
     * Ahead of need: block states and items that are about to be drawn (a chunk that just arrived, the slots of a
     * menu that just opened, the player's inventory after joining) are baked on a background thread of the lowest
     * priority, so the chunk mesher and the render thread find them ready. Only a hint: a full queue drops it, and
     * anything not prepared in time is baked on first use as before.
     */
    public static void prepare(Object stateOrItem) {
        Session s = current;
        if (s == null || s.map.full || stateOrItem == null) {
            return;
        }
        if (stateOrItem instanceof BlockState st && s.states != null && s.states.resolved.containsKey(st)) {
            return;
        }
        if (stateOrItem instanceof Item it && itemsNow != null && itemsNow.resolved.containsKey(it)) {
            return;
        }
        if (PREPARE.offer(stateOrItem)) {
            startPreparer();
        }
    }

    private static synchronized void startPreparer() {
        if (preparer != null) {
            return;
        }
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Object o = PREPARE.take();
                    Session s = current;
                    if (s == null || s.map.full) {
                        continue;
                    }
                    if (o instanceof BlockState st && s.states != null) {
                        s.states.get(st);
                    } else if (o instanceof Item it && itemsNow != null) {
                        itemsNow.get(it);
                    } else if (o instanceof net.minecraft.world.level.chunk.LevelChunkSection sec) {
                        // Only the section's palette: cheap, and a hint (a concurrent change at worst skips an entry).
                        try {
                            sec.getStates().maybeHas(st -> {
                                prepare(st);
                                return false;
                            });
                        } catch (Throwable ignored) {
                        }
                    }
                } catch (InterruptedException e) {
                    return;
                } catch (Throwable e) {
                    Guard.fail(Feature.MEM_LAZY_MODELS, e);
                }
            }
        }, PREPARE_THREAD);
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        preparer = t;
        t.start();
    }

    public static final class Session {
        final ModelBakery bakery;
        final java.util.function.BiConsumer<? super ModelResourceLocation, ? super UnbakedModel> loop;
        final Map<ModelResourceLocation, UnbakedModel> top;
        final BakedMap map;
        /** Multipart bakes shared between lazy bakes, the same way MultipartShare shares them inside a pass. */
        final Map<Object, Map<Object, Object>> multipart = new IdentityHashMap<>();
        volatile StateMap states;
        final Set<ItemSnapshot> items = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
        /** Set after ModifyBakingResult: later changes to the top level map must not reach the snapshots. */
        volatile boolean frozen;
        volatile boolean prebakeStarted;

        Session(ModelBakery bakery, java.util.function.BiConsumer<? super ModelResourceLocation, ? super UnbakedModel> loop,
                Map<ModelResourceLocation, UnbakedModel> top) {
            this.bakery = bakery;
            this.loop = loop;
            this.top = top;
            this.map = new BakedMap(this);
        }

        public void freeze() {
            frozen = true;
        }

        /**
         * Whether a model's bake reads nothing but its JSON and the stitched sprites: vanilla's BlockModel without a custom
         * geometry loader (parents included), and vanilla's variant and multipart lists made of such models, overrides
         * included. Custom loaders and mods' own model classes may read state other reload listeners set later (seen
         * on the pack: Tinkers' tool models validate modifier textures against a listener that finishes after the bake),
         * so they are baked at vanilla's moment, inside bakeModels.
         */
        private static boolean pure(UnbakedModel u, Map<ResourceLocation, UnbakedModel> unbaked, int depth,
                                    IdentityHashMap<Object, Boolean> pure) {
            if (u == null) {
                return true;
            }
            Boolean known = pure.get(u);
            if (known != null) {
                return known;
            }
            boolean r;
            Class<?> c = u.getClass();
            if (depth > 64) {
                r = false;
            } else if (c == net.minecraft.client.renderer.block.model.BlockModel.class) {
                r = !rip.antimatter.platform.Seam.customGeometry((net.minecraft.client.renderer.block.model.BlockModel) u);
            } else {
                r = c == net.minecraft.client.renderer.block.model.MultiVariant.class
                        || c == net.minecraft.client.renderer.block.model.multipart.MultiPart.class;
            }
            if (r) {
                pure.put(u, Boolean.TRUE); // cycles count as pure until proven otherwise
                for (net.minecraft.resources.ResourceLocation dep : u.getDependencies()) {
                    if (!pure(unbaked.get(dep), unbaked, depth + 1, pure)) {
                        r = false;
                        break;
                    }
                }
            }
            pure.put(u, r);
            return r;
        }

        /** While the models that are not pure are baked: the earliest pure top level model (loop index) per bake cache key. */
        private Map<Object, Integer> earliestPure;
        private ModelResourceLocation[] order;
        /** Loop index of the model that is not pure being baked now, -1 outside that pass. */
        private int impureIndex = -1;

        /**
         * Inside bakeModels, in vanilla's order: every top level model that is not pure is baked now, as vanilla would.
         *
         * <p>Vanilla's bake cache keeps the first bake of each sub-model (location, rotation, uv lock), and a custom
         * loader may bake a shared sub-model with sprites of its own. So whoever bakes a shared sub-model first decides
         * what everyone else gets, and vanilla's first is the earliest in its loop order. When a model baked here asks
         * for a sub-model that a pure model earlier in the loop also uses, that pure model is baked first (the cache
         * then holds its version, as in vanilla); a sub-model only later pure models use is baked by this model, and
         * they get its version later, as in vanilla.
         */
        void bakeImpureNow() {
            var access = (rip.antimatter.mixin.memlazy.ModelBakeryLazyAccess) bakery;
            Map<net.minecraft.resources.ResourceLocation, UnbakedModel> unbaked = access.antimatter$unbaked();
            long t0 = System.nanoTime();
            order = top.keySet().toArray(new ModelResourceLocation[0]);
            // Classification ends before any bake. A session can outlive this pass by hours.
            var pure = new IdentityHashMap<Object, Boolean>();
            boolean[] impure = new boolean[order.length];
            int n = 0;
            for (int i = 0; i < order.length; i++) {
                impure[i] = !pure(top.get(order[i]), unbaked, 0, pure);
                if (impure[i]) {
                    n++;
                }
            }
            int interleaved = 0;
            if (n > 0) {
                earliestPure = new HashMap<>();
                try {
                    java.lang.reflect.Constructor<?> key = Class.forName("net.minecraft.client.resources.model.ModelBakery$BakedCacheKey")
                            .getDeclaredConstructor(net.minecraft.resources.ResourceLocation.class, com.mojang.math.Transformation.class, boolean.class);
                    key.setAccessible(true);
                    ModelKeys variants = ModelKeys.start(pure, key.getDeclaringClass());
                    for (int i = 0; i < order.length; i++) {
                        if (!impure[i]) {
                            staticKeys(top.get(order[i]), key, i, variants);
                        }
                    }
                    if (variants != null) {
                        variants.report();
                    }
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
                InterceptCache cache = new InterceptCache(this);
                cache.putAllRaw(access.antimatter$bakedCache());
                access.antimatter$setBakedCache(cache);
                synchronized (map) {
                    long before = cache.interleaved;
                    try {
                        for (int i = 0; i < order.length; i++) {
                            if (impure[i]) {
                                impureIndex = i;
                                map.get(order[i]);
                            }
                        }
                    } finally {
                        impureIndex = -1;
                        earliestPure = null;
                    }
                    interleaved = (int) (cache.interleaved - before);
                }
            }
            order = null;
            EAGER.addAndGet(n);
            Log.info(String.format(Locale.ROOT, "Lazy models: %d of %d top level models use custom loaders or mods' model classes and were baked now, as vanilla does, with %d pure models baked before them where vanilla's order shares a sub-model (%.0f ms); the rest wait for first use",
                    n, top.size(), interleaved, (System.nanoTime() - t0) / 1e6));
        }

        /** The bake cache keys a pure model asks for: its variants (location, rotation, uv lock) and its item overrides. */
        private void staticKeys(UnbakedModel u, java.lang.reflect.Constructor<?> key, int index, ModelKeys variants) throws ReflectiveOperationException {
            if (u instanceof net.minecraft.client.renderer.block.model.MultiVariant mv) {
                for (net.minecraft.client.renderer.block.model.Variant v : mv.getVariants()) {
                    if (variants == null || !variants.indexed(v, key, earliestPure)) {
                        earliestPure.putIfAbsent(key.newInstance(v.getModelLocation(), v.getRotation(), v.isUvLocked()), index);
                    }
                }
            } else if (u instanceof net.minecraft.client.renderer.block.model.multipart.MultiPart mp) {
                for (net.minecraft.client.renderer.block.model.multipart.Selector sel : mp.getSelectors()) {
                    staticKeys(sel.getVariant(), key, index, variants);
                }
            } else if (u instanceof net.minecraft.client.renderer.block.model.BlockModel bm) {
                for (net.minecraft.client.renderer.block.model.ItemOverride o : bm.getOverrides()) {
                    earliestPure.putIfAbsent(key.newInstance(o.getModel(), BlockModelRotation.X0_Y0.getRotation(), BlockModelRotation.X0_Y0.isUvLocked()), index);
                }
            }
        }

        /** The bakery's bake cache during and after the pass above: a miss there may bake an earlier pure model first. */
        static final class InterceptCache extends HashMap<Object, BakedModel> {
            private final Session s;
            long interleaved;

            InterceptCache(Session s) {
                this.s = s;
            }

            void putAllRaw(Map<Object, BakedModel> m) {
                super.putAll(m);
            }

            @Override
            public BakedModel get(Object k) {
                BakedModel v = super.get(k);
                if (v == null && s.impureIndex >= 0 && s.earliestPure != null) {
                    Integer p = s.earliestPure.get(k);
                    if (p != null && p < s.impureIndex && s.map.pendingContains(s.order[p])) {
                        interleaved++;
                        s.map.get(s.order[p]);
                        v = super.get(k);
                    }
                }
                return v;
            }
        }

        public void addItems(ItemSnapshot s) {
            synchronized (map) {
                items.add(s);
            }
        }

        /** Before the top level map changes after the snapshots were taken: fill the snapshots first. */
        void beforeChange() {
            if (!frozen) {
                return;
            }
            StateMap sm = states;
            if (sm != null) {
                sm.resolveAll();
            }
            for (ItemSnapshot s : new ArrayList<>(items)) {
                s.resolveAll();
            }
        }

        /**
         * One model: vanilla's loop body for this key. It puts its result into the top level map, which hands it back
         * to the caller (BakedMap.resolve) instead of storing it. Caller holds the map lock.
         */
        BakedModel bake(ModelResourceLocation key, UnbakedModel model) {
            if (bakery.getBakedTopLevelModels() != map) {
                // The loop body puts its result into the bakery's map; if that is not this map the result would be lost.
                IllegalStateException e = new IllegalStateException("lazy bake of " + key + " before the lazy map was installed");
                Guard.fail(Feature.MEM_LAZY_MODELS, e);
                throw e;
            }
            long t0 = System.nanoTime();
            List<Material> missing = new ArrayList<>(0);
            List<Material> outer = MISSING.get();
            MISSING.set(missing);
            Map<Object, Map<Object, Object>> before = MultipartShare.enter(Feature.MEM_MULTIPART.on() ? multipart : null);
            boolean share = Feature.MEM_MODELS.on(), outerShare = ModelShare.inLazyBake();
            if (share) {
                ModelShare.lazyBake(true);
            }
            try {
                loop.accept(key, model);
            } finally {
                if (share) {
                    ModelShare.lazyBake(outerShare);
                }
                MultipartShare.exit(before);
                if (outer == null) {
                    MISSING.remove();
                } else {
                    MISSING.set(outer);
                }
                BAKE_NANOS.addAndGet(System.nanoTime() - t0);
            }
            if (!missing.isEmpty()) {
                MANAGER_LOG.warn("Missing textures in model {}:\n{}", key, missing.stream().distinct().sorted(Material.COMPARATOR)
                        .map(m -> "    " + m.atlasLocation() + ":" + m.texture()).collect(Collectors.joining("\n")));
            }
            return null;
        }
    }

    /**
     * The texture getter vanilla's loadModels hands to bakeModels, wrapped: it answers the same, and while a lazy bake
     * runs on this thread it notes the materials the atlas did not have (vanilla's own getter puts them in a table it
     * logs right after its loop, before any lazy bake).
     */
    public static ModelBakery.TextureGetter trackMissing(ModelBakery.TextureGetter vanilla) {
        return (loc, mat) -> {
            TextureAtlasSprite sprite = vanilla.get(loc, mat);
            List<Material> l = MISSING.get();
            if (l != null && sprite != null && MissingTextureAtlasSprite.getLocation().equals(sprite.contents().name())
                    && !MissingTextureAtlasSprite.getLocation().equals(mat.texture())) {
                l.add(mat);
            }
            return sprite;
        };
    }

    /**
     * The top level model map. The HashMap it extends holds what is baked (and what mods put); {@code pending} holds
     * the keys not baked yet. Every method takes the lock; every whole-map method bakes the rest first.
     */
    public static final class BakedMap extends HashMap<ModelResourceLocation, BakedModel> {
        final Session session;
        /** Vanilla's top level models, in its iteration order (the bake loop's order). */
        private final Map<ModelResourceLocation, ?> top;
        private final Function<ModelResourceLocation, BakedModel> baker;
        private final Runnable beforeChange;
        private Set<ModelResourceLocation> pending;
        /** Keys mods added that vanilla's loop did not have, in the order they came (for the rebuild order). */
        private final Set<ModelResourceLocation> extra = new LinkedHashSet<>();
        volatile boolean full;

        BakedMap(Session session) {
            this(session, session.top, k -> session.bake(k, session.top.get(k)), session::beforeChange);
        }

        /** Tests: any key set, any baker. */
        BakedMap(Session session, Map<ModelResourceLocation, ?> top, Function<ModelResourceLocation, BakedModel> baker, Runnable beforeChange) {
            this.session = session;
            this.top = top;
            this.baker = baker;
            this.beforeChange = beforeChange;
            this.pending = new java.util.HashSet<>(top.keySet());
        }

        synchronized boolean pendingContains(Object k) {
            return !full && pending.contains(k);
        }

        int bakedCount() {
            synchronized (this) {
                return super.size();
            }
        }

        /** The key whose bake runs on {@code captureThread} now: its loop body's put lands in {@code captured}. */
        private ModelResourceLocation captureKey;
        private Thread captureThread;
        private BakedModel captured;

        private void resolve(Object k) {
            if (!full && pending.remove(k)) {
                ModelResourceLocation key = (ModelResourceLocation) k;
                ModelResourceLocation pk = captureKey;
                Thread pt = captureThread;
                BakedModel pc = captured;
                captureKey = key;
                captureThread = Thread.currentThread();
                captured = null;
                BakedModel m;
                long t0 = System.nanoTime();
                try {
                    m = baker.apply(key);
                    if (captured != null) {
                        m = captured;
                    }
                } finally {
                    captureKey = pk;
                    captureThread = pt;
                    captured = pc;
                }
                if (m != null) {
                    super.put(key, m);
                }
                String tn = Thread.currentThread().getName();
                if (tn.equals("Antimatter model prebake") || tn.equals(PREPARE_THREAD)) {
                    PREBAKED.incrementAndGet();
                } else {
                    LAZY_BAKED.incrementAndGet();
                    if (loaded && tn.equals("Render thread")) {
                        RenderBakes.note(System.nanoTime() - t0);
                    }
                }
            }
        }

        /** Everything baked, then rebuilt in vanilla's insertion order: top level order first, then what mods added. */
        private void materialize() {
            if (full) {
                return;
            }
            long t0 = System.nanoTime();
            int n = pending.size();
            for (ModelResourceLocation k : top.keySet()) {
                resolve(k);
            }
            HashMap<ModelResourceLocation, BakedModel> now = new HashMap<>();
            for (Map.Entry<ModelResourceLocation, BakedModel> e : super.entrySet()) {
                now.put(e.getKey(), e.getValue());
            }
            super.clear();
            for (ModelResourceLocation k : top.keySet()) {
                if (now.containsKey(k)) {
                    super.put(k, now.remove(k));
                }
            }
            for (ModelResourceLocation k : extra) {
                if (now.containsKey(k)) {
                    super.put(k, now.remove(k));
                }
            }
            super.putAll(now);
            pending = java.util.Collections.emptySet();
            full = true;
            String by = caller();
            fullBy = by;
            Log.info(String.format(Locale.ROOT, "Lazy models: the whole model map was asked for by %s; baked the %d left in %.0f ms (from here the map is plain)",
                    by, n, (System.nanoTime() - t0) / 1e6));
        }

        private static String caller() {
            for (StackTraceElement e : new Throwable().getStackTrace()) {
                String c = e.getClassName();
                if (!c.startsWith("rip.antimatter.memory.LazyModels") && !c.startsWith("java.") && !c.startsWith("jdk.")
                        && !c.startsWith("com.google.common.")) {
                    return c + "." + e.getMethodName();
                }
            }
            return "?";
        }

        private void change(Object k) {
            beforeChange.run();
            resolve(k);
        }

        private void noteKey(ModelResourceLocation k) {
            if (!full && !top.containsKey(k)) {
                extra.add(k);
            }
        }

        @Override
        public synchronized BakedModel get(Object k) {
            resolve(k);
            return super.get(k);
        }

        @Override
        public synchronized BakedModel getOrDefault(Object k, BakedModel def) {
            resolve(k);
            return super.getOrDefault(k, def);
        }

        @Override
        public synchronized boolean containsKey(Object k) {
            resolve(k);
            return super.containsKey(k);
        }

        @Override
        public synchronized BakedModel put(ModelResourceLocation k, BakedModel v) {
            if (captureThread == Thread.currentThread() && k != null && k.equals(captureKey)) {
                captured = v;
                return null;
            }
            change(k);
            noteKey(k);
            return super.put(k, v);
        }

        @Override
        public synchronized BakedModel putIfAbsent(ModelResourceLocation k, BakedModel v) {
            change(k);
            noteKey(k);
            return super.putIfAbsent(k, v);
        }

        @Override
        public synchronized BakedModel remove(Object k) {
            change(k);
            return super.remove(k);
        }

        @Override
        public synchronized boolean remove(Object k, Object v) {
            change(k);
            return super.remove(k, v);
        }

        @Override
        public synchronized boolean replace(ModelResourceLocation k, BakedModel o, BakedModel v) {
            change(k);
            return super.replace(k, o, v);
        }

        @Override
        public synchronized BakedModel replace(ModelResourceLocation k, BakedModel v) {
            change(k);
            return super.replace(k, v);
        }

        @Override
        public synchronized BakedModel computeIfAbsent(ModelResourceLocation k, Function<? super ModelResourceLocation, ? extends BakedModel> f) {
            change(k);
            noteKey(k);
            BakedModel v = super.get(k);
            if (v == null && (v = f.apply(k)) != null) super.put(k, v);
            return v;
        }

        @Override
        public synchronized BakedModel computeIfPresent(ModelResourceLocation k, BiFunction<? super ModelResourceLocation, ? super BakedModel, ? extends BakedModel> f) {
            // Not HashMap's own: what a mod does in there may look at other models, and the first look at one puts it into this map (No Man's Land).
            change(k);
            BakedModel v = super.get(k);
            return v == null ? null : keep(k, f.apply(k, v));
        }

        @Override
        public synchronized BakedModel compute(ModelResourceLocation k, BiFunction<? super ModelResourceLocation, ? super BakedModel, ? extends BakedModel> f) {
            change(k);
            noteKey(k);
            return keep(k, f.apply(k, super.get(k)));
        }

        @Override
        public synchronized BakedModel merge(ModelResourceLocation k, BakedModel v, BiFunction<? super BakedModel, ? super BakedModel, ? extends BakedModel> f) {
            change(k);
            noteKey(k);
            BakedModel before = super.get(k);
            return keep(k, before == null ? v : f.apply(before, v));
        }

        private BakedModel keep(ModelResourceLocation k, BakedModel v) {
            if (v == null) super.remove(k);
            else super.put(k, v);
            return v;
        }

        @Override
        public synchronized void putAll(Map<? extends ModelResourceLocation, ? extends BakedModel> m) {
            for (Map.Entry<? extends ModelResourceLocation, ? extends BakedModel> e : m.entrySet()) {
                put(e.getKey(), e.getValue());
            }
        }

        @Override
        public synchronized void clear() {
            beforeChange.run();
            materialize();
            super.clear();
        }

        @Override
        public synchronized int size() {
            materialize();
            return super.size();
        }

        @Override
        public synchronized boolean isEmpty() {
            materialize();
            return super.isEmpty();
        }

        @Override
        public synchronized boolean containsValue(Object v) {
            materialize();
            return super.containsValue(v);
        }

        @Override
        public synchronized Set<ModelResourceLocation> keySet() {
            materialize();
            return super.keySet();
        }

        @Override
        public synchronized Collection<BakedModel> values() {
            materialize();
            return super.values();
        }

        @Override
        public synchronized Set<Map.Entry<ModelResourceLocation, BakedModel>> entrySet() {
            materialize();
            return super.entrySet();
        }

        @Override
        public synchronized void forEach(BiConsumer<? super ModelResourceLocation, ? super BakedModel> action) {
            materialize();
            super.forEach(action);
        }

        @Override
        public synchronized void replaceAll(BiFunction<? super ModelResourceLocation, ? super BakedModel, ? extends BakedModel> f) {
            beforeChange.run();
            materialize();
            super.replaceAll(f);
        }

        @Override
        public synchronized Object clone() {
            materialize();
            return super.clone();
        }

        @Override
        public synchronized boolean equals(Object o) {
            materialize();
            return super.equals(o);
        }

        @Override
        public synchronized int hashCode() {
            materialize();
            return super.hashCode();
        }

        @Override
        public synchronized String toString() {
            materialize();
            return super.toString();
        }
    }

    /**
     * BlockModelShaper's state map: every state of every block registered when the models were loaded, each mapped to
     * the top level model of its variant or the missing model, looked up on first use.
     */
    public static final class StateMap extends AbstractMap<BlockState, BakedModel> {
        final BakedMap top;
        final BakedModel missing;
        final ConcurrentHashMap<BlockState, BakedModel> resolved = new ConcurrentHashMap<>();
        private final int size;
        private volatile Map<BlockState, BakedModel> all;

        StateMap(BakedMap top, BakedModel missing) {
            this.top = top;
            this.missing = missing;
            int n = 0;
            for (Block b : BuiltInRegistries.BLOCK) {
                n += b.getStateDefinition().getPossibleStates().size();
            }
            this.size = n;
        }

        @Override
        public BakedModel get(Object k) {
            if (k == null) {
                return null;
            }
            BakedModel m = resolved.get(k);
            if (m != null || !(k instanceof BlockState st)) {
                return m;
            }
            var key = BuiltInRegistries.BLOCK.getResourceKey(st.getBlock());
            if (key.isEmpty()) {
                return null;
            }
            ResourceLocation rl = key.get().location();
            m = top.getOrDefault(BlockModelShaper.stateToModelLocation(rl, st), missing);
            if (m == null) {
                return null;
            }
            BakedModel prev = resolved.putIfAbsent(st, m);
            return prev != null ? prev : m;
        }

        @Override
        public boolean containsKey(Object k) {
            return get(k) != null;
        }

        @Override
        public int size() {
            return size;
        }

        @Override
        public boolean isEmpty() {
            return size == 0;
        }

        boolean filled;

        void resolveAll() {
            if (filled) {
                return;
            }
            for (Block b : BuiltInRegistries.BLOCK) {
                for (BlockState st : b.getStateDefinition().getPossibleStates()) {
                    get(st);
                }
            }
            filled = true;
        }

        @Override
        public Set<Map.Entry<BlockState, BakedModel>> entrySet() {
            Map<BlockState, BakedModel> a = all;
            if (a == null) {
                synchronized (this) {
                    if (all == null) {
                        Map<BlockState, BakedModel> m = new IdentityHashMap<>();
                        for (Block b : BuiltInRegistries.BLOCK) {
                            for (BlockState st : b.getStateDefinition().getPossibleStates()) {
                                m.put(st, get(st));
                            }
                        }
                        all = java.util.Collections.unmodifiableMap(m);
                    }
                    a = all;
                }
            }
            return a.entrySet();
        }

        @Override
        public BakedModel put(BlockState k, BakedModel v) {
            BakedModel old = get(k);
            resolved.put(k, v);
            all = null;
            return old;
        }
    }

    /** One item model shaper's lazy view: item to model, resolved through the top level map on first use. */
    public static final class ItemSnapshot {
        public final ConcurrentHashMap<Item, BakedModel> resolved = new ConcurrentHashMap<>();
        private final Map<Item, ModelResourceLocation> locations;
        private final BakedMap top;
        private final BakedModel missing;
        boolean filled;

        ItemSnapshot(Map<Item, ModelResourceLocation> locations, BakedMap top, BakedModel missing) {
            this.locations = locations;
            this.top = top;
            this.missing = missing;
        }

        /** The model vanilla's rebuildCache would have stored for this item, or null when the item has no location. */
        public BakedModel get(Item item) {
            BakedModel m = resolved.get(item);
            if (m != null) {
                return m;
            }
            ModelResourceLocation loc = locations.get(item);
            if (loc == null) {
                return null;
            }
            m = top.getOrDefault(loc, missing);
            if (m == null) {
                return null;
            }
            BakedModel prev = resolved.putIfAbsent(item, m);
            return prev != null ? prev : m;
        }

        void resolveAll() {
            if (filled) {
                return;
            }
            for (Item i : new ArrayList<>(locations.keySet())) {
                get(i);
            }
            filled = true;
        }
    }
}
