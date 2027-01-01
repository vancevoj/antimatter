package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.GpuWarnlistManager;
import net.minecraft.client.resources.FoliageColorReloadListener;
import net.minecraft.client.resources.GrassColorReloadListener;
import net.minecraft.client.resources.SplashManager;
import net.minecraft.client.resources.language.LanguageManager;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.PeriodicNotificationManager;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Unit;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Two-phase first load: reach the title screen when what it needs is loaded, finish the rest in the background.
 *
 * <p>Early group (title screen needs): Forge mod loading, branding, language, textures, sounds, splashes,
 * fonts, grass and foliage colours, GUI sprites, core shaders, GPU warnlist, regional notices. Exact vanilla
 * classes only, and only after the loader found no foreign mixin in them that reads deferred state.
 * Everything else, including every mod listener, is late.
 *
 * <p>While the late group is pending: world loads wait in the vanilla loading loop, server connections and
 * screens that are not vanilla menus wait behind a short "finishing load" screen, resource reloads queue up,
 * and item, block and entity draws are skipped. When the late group fails, a full vanilla reload runs.
 */
public final class Deferred {
    private static final Set<Class<?>> EARLY_CLASSES = Set.of(LanguageManager.class, TextureManager.class, SoundManager.class,
            SplashManager.class, FontManager.class, GrassColorReloadListener.class, FoliageColorReloadListener.class,
            GpuWarnlistManager.class, PeriodicNotificationManager.class,
            // Entity model layers: code only, no resources, no other listener. Title screen mods draw players with them.
            EntityModelSet.class);

    private static final ConcurrentLinkedQueue<Runnable> QUEUE = new ConcurrentLinkedQueue<>();
    private static boolean initialSeen;
    private static volatile SplitReload active;
    private static volatile boolean pending;
    private static volatile boolean fallbackRunning;
    private static volatile boolean pendingReloadRequest;
    private static CompletableFuture<Void> deferredReload = new CompletableFuture<>();
    private static volatile String status = "";
    private static ForkJoinPool latePool;
    private static String pack = "unknown";
    private static double earlyDoneS = -1;
    private static double lateDoneS = -1;
    private static int lateListeners;
    /** Mods (by id) with a reload listener in the background part: their code may read what it has not applied yet. */
    private static volatile java.util.Set<String> lateMods = java.util.Set.of();
    private static boolean initialReload;
    /** This split's early group has finished (its loading screen is over). Game thread only. */
    private static boolean earlyFinished;
    /** A late failure that arrived before the early group finished; handled when it does. Game thread only. */
    private static Throwable lateFailure;
    /** Failed vanilla reloads while a fallback runs (the second one ends the fallback). Game thread only. */
    private static int fallbackFailures;

    private Deferred() {
    }

    public static boolean pending() {
        return pending;
    }

    /** Something waits for the background part now (a join, a screen that needs it): need-time learning. */
    public static void needed(String why) {
        if (pending) {
            NeedTime.early(why.startsWith("join") ? "join" : why);
        }

    }

    public static float progress() {
        SplitReload r = active;
        return r == null ? 1f : r.lateProgress();
    }

    public static String status() {
        return status;
    }

    private static final ThreadLocal<Boolean> MAIN = ThreadLocal.withInitial(() -> false);

    /** The game's own resource manager is creating its reload instance on this thread (see the split point mixins). */
    public static void mainReload(boolean on) {
        MAIN.set(on);
    }

    public static boolean mainReload() {
        return MAIN.get();
    }

    /** Mods with a reload listener in the background part of the current (or last) split. */
    public static java.util.Set<String> lateMods() {
        return lateMods;
    }

    // ---------------------------------------------------------------- classification

    /** Listeners the title screen needs. Exact vanilla classes (mod subclasses go late) plus Forge's own loader. */
    public static boolean isEarly(PreparableReloadListener l) {
        Class<?> c = l.getClass();
        if (EARLY_CLASSES.contains(c)) {
            return true;
        }
        String n = c.getName();
        if (n.startsWith("net.minecraftforge.client.loading.ClientModLoader$$Lambda")
                || n.startsWith("net.minecraftforge.internal.BrandingControl$$Lambda")) {
            return true;
        }
        // Core shader loader: the anonymous listener GameRenderer.createReloadListener() returns.
        return c.getEnclosingClass() == GameRenderer.class || n.startsWith(GameRenderer.class.getName() + "$");
    }

    // ---------------------------------------------------------------- creation

    /**
     * Called for every client resource reload instead of SimpleReloadInstance.create. Returns null to let
     * vanilla create its own instance.
     */
    public static SplitReload maybeSplit(ResourceManager rm, List<PreparableReloadListener> listeners, Executor bg, Executor game,
                                         CompletableFuture<Unit> waitingFor, boolean profiled) {
        boolean initial = !initialSeen;
        initialSeen = true;
        // The split's own gates must all be in before it starts: check the hooks MixinExtras applied late.
        ee.vance.antimatter.core.HookAudit.drain();
        if (!Feature.BOOT_SPLIT.on() || pending || profiled) {
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        // Later reloads (resource pack changes) split too, but only on menus: in a world everything is needed at once.
        if (!initial && (!Config.bootSplitLater || mc.level != null || fallbackRunning)) {
            return null;
        }
        try {
            if (initial) {
                pack = BootState.fingerprint(mc.options.resourcePacks);
                if (BootState.vanillaOrder(pack)) {
                    Guard.disable(Feature.BOOT_SPLIT, "an earlier two-phase load of this pack did not finish");
                    return null;
                }
            }
            initialReload = initial;
            List<Class<?>> earlyClasses = new ArrayList<>();
            int lateCount = 0;
            java.util.Set<String> owners = new java.util.TreeSet<>();
            for (PreparableReloadListener l : listeners) {
                if (isEarly(l)) {
                    earlyClasses.add(l.getClass());
                } else {
                    lateCount++;
                    String o = ModOwner.of(l.getClass());
                    // Antimatter's own listeners are known (and read by nothing that runs during a join's hold).
                    // Fabric API's modules are to Fabric what Forge's own listeners are there.
                    if (!o.equals("minecraft") && !o.equals("forge") && !o.equals("antimatter") && !o.startsWith("fabric-")) {
                        owners.add(o);
                    }
                }
            }
            if (earlyClasses.isEmpty()) {
                return null;
            }
            long scanStart = System.nanoTime();
            String why = ee.vance.antimatter.core.ForeignPatches.on(earlyClasses.stream().filter(k -> !k.isHidden()).map(Class::getName).toArray(String[]::new));
            Log.info(String.format("Early listener mixin scan took %.0f ms", (System.nanoTime() - scanStart) / 1e6));
            if (why != null) {
                Guard.disable(Feature.BOOT_SPLIT, why);
                return null;
            }
            if (lateCount == 0) {
                return null;
            }
            lateListeners = lateCount;
            lateMods = java.util.Collections.unmodifiableSet(owners);
            JoinGate.newSplit();
            earlyFinished = false;
            lateFailure = null;
            int cores = Runtime.getRuntime().availableProcessors();
            latePool = new ForkJoinPool(Math.max(1, Config.bootLateThreads > 0 ? Config.bootLateThreads : cores / 2), Deferred::worker,
                    (t, e) -> Log.error("Deferred load worker failed", e), true);
            Executor lateGame = QUEUE::add;
            ReloadTrace trace = ReloadTrace.start("client resources, two-phase");
            SplitReload r = new SplitReload(rm, listeners, Deferred::isEarly, bg, l -> latePool, game,
                    l -> NeedTime.applyFor(l, lateGame), lateGame, waitingFor, trace);
            active = r;
            LoadBar.reset();
            pending = true;
            status = "Loading";
            BootClock.mark("split.start");
            Log.info("Two-phase load: " + r.earlyCount() + " listeners before the title screen, " + r.lateCount() + " after (" + (latePool.getParallelism()) + " threads until the title)");
            r.done().whenComplete((v, ex) -> game.execute(() -> earlyDone(ex)));
            // Through the late queue too (see SplitReload): it also runs inside vanilla's server wait loop.
            r.lateDone().whenComplete((v, ex) -> lateGame.execute(() -> lateDone(ex)));
            if (trace != null) {
                trace.finishWhen(r.lateDone());
            }
            return r;
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_SPLIT, t);
            pending = false;
            return null;
        }
    }

    private static ForkJoinWorkerThread worker(ForkJoinPool pool) {
        ForkJoinWorkerThread t = new ForkJoinWorkerThread(pool) {
        };
        t.setName("Worker-Deferred-" + WORKERS.incrementAndGet());
        t.setDaemon(true);
        t.setContextClassLoader(Deferred.class.getClassLoader());
        return t;
    }

    private static final AtomicInteger WORKERS = new AtomicInteger();

    private static void earlyDone(Throwable ex) {
        earlyDoneS = BootClock.now();
        BootClock.mark("split.early.done");
        earlyFinished = true;
        if (ex != null) {
            // Vanilla handles a failed first phase: its loading screen rolls the resource packs back and reloads (or
            // stops the game). That reload replaces this whole load; the late group fails with the early one.
            beginFallback();
            return;
        }
        if (lateFailure != null) {
            Throwable f = lateFailure;
            lateFailure = null;
            startFallback(f);
            return;
        }
        if (initialReload) {
            BootState.setPending(pack);
        }
        // Java 17 fixes a fork-join pool's size at construction. The workers keep their original budget.
    }

    private static void lateDone(Throwable ex) {
        if (fallbackRunning) {
            return; // a vanilla reload replaces this load and ends it (fallbackReloadDone)
        }
        if (ex != null) {
            if (!earlyFinished) {
                // Failed before the loading screen ended: everything stays held back, handled in earlyDone.
                lateFailure = ex;
                return;
            }
            startFallback(ex);
            return;
        }
        finish(false);
    }

    /** The late group failed: a full vanilla reload replaces it. Until that reload is over, everything stays held. */
    private static void startFallback(Throwable ex) {
        Log.error("Background load failed, running a full vanilla reload instead", ex);
        if (initialReload) {
            BootState.markFailed(pack);
        }
        beginFallback();
        Minecraft.getInstance().reloadResourcePacks();
    }

    private static void beginFallback() {
        if (fallbackRunning) {
            return;
        }
        fallbackRunning = true;
        fallbackFailures = 0;
        status = "Reloading";
        QUEUE.clear();
        HELD.clear();
    }

    /**
     * Every client reload vanilla creates itself (not split). While a fallback runs, its end ends the fallback:
     * success, or the failure of vanilla's recovery reload. The reload future cannot be used for this: vanilla
     * completes it only on success and recovers from a failure with a reload of its own.
     */
    public static void onVanillaReload(ReloadInstance r) {
        if (!fallbackRunning || r == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        r.done().whenComplete((v, ex) -> mc.execute(() -> fallbackReloadDone(ex)));
    }

    private static void fallbackReloadDone(Throwable ex) {
        if (!fallbackRunning) {
            return;
        }
        if (ex != null && ++fallbackFailures < 2) {
            // Vanilla now rolls the resource packs back and reloads (watched too), or stops the game the vanilla way.
            return;
        }
        finish(true);
    }

    private static void finish(boolean afterFallback) {
        lateDoneS = BootClock.now();
        pending = false;
        fallbackRunning = false;
        if (initialReload) {
            BootState.clearPending();
        }
        BootClock.mark("loaded.full");
        NeedTime.finish();
        JoinGate.loaded();
        // latePool is not shut down: a listener may keep the executor it was given (vanilla's never shuts down);
        // its idle workers end by themselves.
        Log.info(String.format("Background load %s: title screen at %.2f s, everything loaded at %.2f s (%d listeners in the background)",
                afterFallback ? "finished by a full reload" : "finished", earlyDoneS, lateDoneS, lateListeners));
        Log.info(String.format("Menus in use during the background load: %d frames, %d longer than 50 ms, longest %.0f ms",
                menuFrames, menuFramesOver50, menuFrameMaxNs / 1e6));
        if (pendingReloadRequest) {
            pendingReloadRequest = false;
            CompletableFuture<Void> f = deferredReload;
            deferredReload = new CompletableFuture<>();
            Minecraft.getInstance().reloadResourcePacks().whenComplete((v, e) -> {
                if (e != null) {
                    f.completeExceptionally(e);
                } else {
                    f.complete(null);
                }
            });
        }
    }

    // ---------------------------------------------------------------- per frame

    /**
     * Runs late game thread work with a small time budget, so the title screen stays responsive. While a join waits for
     * it (a loading screen is up), the budget is larger: the player waits for exactly this work.
     */
    public static void frame() {
        menuFrame();
        if (QUEUE.isEmpty() && HELD.isEmpty()) {
            return;
        }
        boolean waited = JoinGate.joining() || Minecraft.getInstance().screen instanceof FinishingLoadScreen;
        long budget = Math.max(1, waited ? Config.bootJoinBudgetMs : Config.bootFrameBudgetMs) * 1_000_000L;
        if (!waited) {
            // The render thread's measured idle time in this frame (limiter sleep, VSync wait) is free: use it too.
            budget = Math.max(budget, ee.vance.antimatter.frame.Governor.remainingNs());
        }
        long start = System.nanoTime();
        long end = start + budget;
        // A heavy apply step (longer than a frame budget last launch) waits while the menus are in use; the queue's other
        // tasks (barrier bookkeeping) go on meanwhile. Applies stay in registration order: the next listener's apply only
        // arrives once this one is done.
        boolean heavyOk = false;
        boolean heavyChecked = false;
        do {
            Runnable r = HELD.isEmpty() ? QUEUE.poll() : null;
            if (r == null) {
                r = HELD.peek();
                if (r == null) {
                    break;
                }
                if (!heavyChecked) {
                    heavyOk = NeedTime.heavyMayRun(waited);
                    heavyChecked = true;
                }
                if (!heavyOk) {
                    // Run whatever else is queued, then stop for this frame.
                    Runnable other;
                    while ((other = QUEUE.poll()) != null) {
                        if (other instanceof NeedTime.Step s && s.heavy) {
                            HELD.add(other);
                        } else {
                            run(other);
                        }
                    }
                    break;
                }
                HELD.poll();
                run(r);
                continue;
            }
            if (r instanceof NeedTime.Step s && s.heavy) {
                HELD.add(r);
                continue;
            }
            run(r);
        } while (System.nanoTime() < end);
        ee.vance.antimatter.frame.Governor.charge(System.nanoTime() - start);
    }

    private static final java.util.ArrayDeque<Runnable> HELD = new java.util.ArrayDeque<>();

    private static long lastFrameNs;
    private static long menuFrames;
    private static long menuFramesOver50;
    private static long menuFrameMaxNs;

    /** How smooth the menus stay while the background part runs: frame gaps after the title, until everything loaded. */
    private static void menuFrame() {
        long now = System.nanoTime();
        Minecraft mc = Minecraft.getInstance();
        if (pending && mc.screen != null && mc.getOverlay() == null && mc.level == null && lastFrameNs != 0 && BootClock.boot("title") >= 0) {
            long gap = now - lastFrameNs;
            if (NeedTime.active()) {
                // Only frames while the player uses the menus count: a step may take its time while nobody looks.
                menuFrames++;
                if (gap > 50_000_000L) {
                    menuFramesOver50++;
                }
                menuFrameMaxNs = Math.max(menuFrameMaxNs, gap);
            }
        }
        lastFrameNs = now;
    }

    private static void run(Runnable r) {
        steps++;
        try {
            r.run();
        } catch (Throwable t) {
            Log.error("Deferred load task failed", t);
        } finally {
            steps--;
        }
    }

    /**
     * A listener of another load (a world's data) starts while the background load runs. Vanilla never runs the two side by
     * side, and a mod may read in its world data what it only has once the game's resources are loaded (Cobblemon: models and
     * textures of berries). So what a mod applies waits, and the background load is finished first. The game's own data does not.
     */
    public static PreparableReloadListener.PreparationBarrier worldData(PreparableReloadListener.PreparationBarrier barrier, PreparableReloadListener listener) {
        if (!pending || fallbackRunning || steps > 0 && Minecraft.getInstance().isSameThread()) {
            return barrier;
        }
        Class<?> c = listener.getClass();
        String mod = ModOwner.of(c);
        if (!ofAMod(mod, c.isHidden())) {
            return barrier;
        }
        Log.info("World data waits for the background load: " + mod + " " + c.getName());
        CompletableFuture<Void> late = lateFuture();
        Minecraft.getInstance().execute(() -> finishNow("world data of " + mod));
        return new PreparableReloadListener.PreparationBarrier() {
            @Override
            public <T> CompletableFuture<T> wait(T value) {
                return barrier.wait(value).thenCombine(late, (v, done) -> v);
            }
        };
    }

    /** Not the game's, the loader's or ours. A lambda inside a class of the game is a mod's: the game has none here. */
    static boolean ofAMod(String owner, boolean lambda) {
        if (owner.equals("minecraft")) {
            return lambda;
        }
        return !owner.equals("neoforge") && !owner.startsWith("antimatter") && !owner.startsWith("fabric-");
    }

    /** Steps of the background load running on the game thread right now. */
    private static int steps;

    /**
     * A mod asks for a texture before its atlas is there (a menu click or a reload hook that vanilla only runs after the
     * whole load): finish the load first, as vanilla would have. A step of the load itself gets vanilla's answer.
     */
    public static void textureNeeded() {
        if (pending && !fallbackRunning && Minecraft.getInstance().isSameThread() && steps == 0) {
            finishNow("a mod needs a texture");
        }
    }

    /** Last resort: finish the late group right now on this thread (no frames meanwhile). */
    public static void finishNow() {
        finishNow("login before everything loaded");
    }

    private static void finishNow(String why) {
        if (!pending || fallbackRunning) {
            return;
        }
        Log.warn("Finishing the background load before continuing: " + why);
        NeedTime.early(why + " (finished on the spot)");
        Minecraft mc = Minecraft.getInstance();
        while (pending) {
            Runnable r = HELD.isEmpty() ? QUEUE.poll() : HELD.poll();
            if (r != null) {
                run(r);
                continue;
            }
            mc.managedBlock(() -> !pending || !QUEUE.isEmpty());
        }
    }

    // ---------------------------------------------------------------- gates

    /** Screens that are vanilla menus (no items, blocks or entities drawn) open right away; others wait. */
    public static boolean safeScreen(Screen s) {
        if (s == null || s instanceof FinishingLoadScreen) {
            return true;
        }
        String n = s.getClass().getName();
        if (n.startsWith("ee.vance.antimatter.client.") || n.startsWith("ee.vance.amshaders.gui.")) return true;
        boolean vanilla = n.startsWith("net.minecraft.client.gui.screens.") || n.startsWith("net.minecraft.class_") || n.startsWith("com.mojang.realmsclient.")
                || n.startsWith("net.minecraftforge.client.gui.");
        if (!vanilla) {
            return false;
        }
        if (s instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>
                || s instanceof net.minecraft.client.gui.screens.advancements.AdvancementsScreen
                || s instanceof net.minecraft.client.gui.screens.CreateFlatWorldScreen
                || s instanceof net.minecraft.client.gui.screens.PresetFlatWorldScreen
                || s instanceof net.minecraft.client.gui.screens.achievement.StatsScreen) return false;
        return !(n.contains(".inventory.") || n.contains(".advancements.") || n.contains(".recipebook.")
                || n.endsWith("CreateFlatWorldScreen") || n.endsWith("PresetFlatWorldScreen") || n.endsWith("StatsScreen"));
    }

    /**
     * Resource reload requested while the background load runs: done right after it. Vanilla's recovery reload
     * after a failed load ({@code error}) is never held back: it replaces the background load.
     */
    public static boolean deferReload(boolean error) {
        if (!pending || fallbackRunning) {
            return false;
        }
        if (error) {
            beginFallback();
            return false;
        }
        pendingReloadRequest = true;
        return true;
    }

    /** Completes when the running background load is done (at once when none is running). */
    public static CompletableFuture<Void> lateFuture() {
        SplitReload r = active;
        if (r == null || !pending) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> f = new CompletableFuture<>();
        r.lateDone().whenComplete((v, e) -> Minecraft.getInstance().execute(() -> f.complete(null)));
        return f;
    }

    public static CompletableFuture<Void> deferredReloadFuture() {
        return deferredReload;
    }

    public static List<String> report() {
        List<String> out = new ArrayList<>();
        if (!Feature.BOOT_SPLIT.on() && earlyDoneS < 0) {
            out.add("Two-phase load: off" + (Guard.failed(Feature.BOOT_SPLIT) ? " (failed this session)" : ""));
            return out;
        }
        if (earlyDoneS < 0) {
            out.add("Two-phase load: not used this session");
            return out;
        }
        out.add(String.format("Two-phase load: title screen at %.2f s, %s", earlyDoneS,
                pending ? String.format("background %.0f%% done", progress() * 100) : String.format("everything loaded at %.2f s", lateDoneS)));
        return out;
    }
}
