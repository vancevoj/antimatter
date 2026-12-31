package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.core.Solo;
import ee.vance.antimatter.start.Start;
import net.minecraft.client.FramerateLimiter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.language.LanguageManager;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Unit;
import net.minecraft.util.Util;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

/**
 * The game's first loading of resources: whether the title may come up, whether everything is there, and what waits when it is not.
 * With {@code boot.split} it runs in two parts ({@link SplitLoad}); the second part's work for the game thread is done here, a few
 * milliseconds per frame and in the time a frame would only wait for its turn. Whoever needs something of the second part earlier (a world,
 * an item in a menu, another resource pack) calls {@link #need()} and gets it finished on the spot.
 */
public final class FirstLoad {
    private static volatile ReloadInstance first;
    private static volatile SplitLoad split, stopped;
    /** The second part is not finished. Read on hot paths. */
    private static volatile boolean pending;
    private static boolean asked, working, failed;
    private static volatile boolean over;
    private static String packs = "";
    private static List<Pack> chosen = List.of();
    private static long titleAt, longest, lastFrame, waited;
    private static int frames, slow;

    private FirstLoad() {
    }

    // ---- how it begins

    /** In the middle of Minecraft's constructor: the packs are chosen, the parts that load for the title are there. */
    public static void ahead(Minecraft mc, LanguageManager languages, TextureManager textures, ShaderManager shaders, AtlasManager atlases, FontManager fonts) {
        if (split != null || !Feature.BOOT_SPLIT.on()) return;
        Start.idle = until -> pump(mc, until);
        if (!Solo.alone()) return;
        BootClock.mark("resources: ahead");
        try {
            String who = patched();
            if (who != null) {
                Log.info("The first load stays in one part: " + who);
                return;
            }
            packs = BootState.fingerprint(mc.options.resourcePacks);
            if (BootState.vanillaOrder(packs)) return;
            chosen = List.copyOf(mc.getResourcePackRepository().getSelectedPacks());
            split = new SplitLoad(mc.getResourcePackRepository().openAllSelected(), languages, textures, shaders, atlases, fonts, Util.backgroundExecutor().forName("resourceLoad"), mc);
        } catch (RuntimeException e) {
            Guard.fail(Feature.BOOT_SPLIT, e);
            if (split != null) split.stop();
            split = null;
        }
    }

    /** The game's methods the two parts do not go through: a patch of somebody else in one of them would be lost. */
    private static final Map<String, List<String>> AROUND = Map.of(
            "net/minecraft/server/packs/resources/SimpleReloadInstance", List.of("of", "startTasks", "prepareTasks", "createBarrierForListener"),
            "net/minecraft/client/resources/language/LanguageManager", List.of("onResourceManagerReload"),
            "net/minecraft/client/renderer/texture/TextureManager", List.of("reload"),
            "net/minecraft/client/renderer/ShaderManager", List.of("reload", "compilePipelines", "apply"),
            "net/minecraft/client/resources/model/sprite/AtlasManager", List.of("reload", "updateSpriteMaps"),
            "net/minecraft/client/gui/font/FontManager", List.of("reload"),
            "net/minecraft/client/sounds/SoundManager", List.of("apply"));

    private static String patched() {
        for (Map.Entry<String, List<String>> e : AROUND.entrySet()) {
            for (String m : e.getValue()) {
                String who = ForeignPatches.observerExcept(e.getKey(), m, "", Set.of());
                if (who != null && !who.startsWith("missing")) return who + " in " + e.getKey().substring(e.getKey().lastIndexOf('/') + 1) + "." + m;   // missing: nobody at all patches that class
            }
        }
        return null;
    }

    /** The packs the game opens for its first load: those that are open already, unless others were chosen meanwhile. */
    public static List<PackResources> packs(PackRepository all, Supplier<List<PackResources>> game) {
        SplitLoad s = split;
        if (s != null && chosen.equals(List.copyOf(all.getSelectedPacks()))) return s.packs;
        if (s != null) drop(s);
        return game.get();
    }

    /** The game is about to make the instance of a reload of its own resources. Null: the game makes its own. */
    public static ReloadInstance instance(ResourceManager manager, List<PreparableReloadListener> listeners, CompletableFuture<Unit> before) {
        if (asked) return null;
        asked = true;
        BootClock.mark("resources: begin");
        SplitLoad s = split;
        if (s == null) return null;
        try {
            if (!same(manager.listPacks().toList(), s.packs) || !s.go(listeners, before)) {
                drop(s);
                return null;
            }
            pending = true;
            s.done().whenComplete((v, e) -> {
                BootClock.mark("resources: title");
                titleAt = System.nanoTime();
            });
            s.all().whenComplete((v, e) -> {
                if (s.open()) s.steps.add(() -> finished(s, e));
            });
            return s;
        } catch (RuntimeException e) {
            Guard.fail(Feature.BOOT_SPLIT, e);
            drop(s);
            return null;
        }
    }

    private static boolean same(List<PackResources> a, List<PackResources> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
        return true;
    }

    /** The instance the game goes on with, whoever made it. */
    public static void began(ReloadInstance r) {
        if (first != null || over) return;
        first = r;
    }

    private static void drop(SplitLoad s) {
        s.stop();
        stopped = s;
        if (split != s) return;
        split = null;
        pending = false;
    }

    /** The title's part failed: the load begins again in the game's order, and so do the next starts with these packs. */
    static void failed(SplitLoad s, Throwable e) {
        Log.error("The first part of the loading failed, everything is loaded again in the game's order", e);
        drop(s);
        stopped = null;
        remember(() -> BootState.markFailed(packs));
    }

    private static void finished(SplitLoad s, Throwable e) {
        if (split != s) return;
        BootClock.mark("resources: all");
        drop(s);
        stopped = null;
        if (e == null) {
            over = true;
            first = null;   // nothing of it stays in memory
            remember(BootState::clearPending);
            Log.info(String.format(java.util.Locale.ROOT, "Loaded in two parts: the rest was there %.0f ms after the title (%d frames meanwhile, longest %.0f ms, %d over 34 ms%s)",
                    (System.nanoTime() - titleAt) / 1e6, frames, longest / 1e6, slow, waited > 0 ? String.format(java.util.Locale.ROOT, ", waited for %.0f ms", waited / 1e6) : ""));
            return;
        }
        Log.error("The second part of the loading failed, everything is loaded again in the game's order", e);
        failed = true;
        remember(() -> BootState.markFailed(packs));
        Minecraft.getInstance().reloadResourcePacks();
    }

    // ---- between frames

    /** At the head of a frame. */
    public static void frame(Minecraft mc) {
        if (mc.gui.overlay() instanceof LoadingOverlay o && o.fadeOutStart == -1 && o.reload.isDone()) o.tick();   // now, not with the next tick
        Replies.notices(mc);
        SplitLoad s = split;
        if (s == null || !s.open()) return;
        if (lastFrame == 0) remember(() -> BootState.setPending(packs));
        long now = System.nanoTime();
        if (lastFrame != 0) {
            frames++;
            longest = Math.max(longest, now - lastFrame);
            if (now - lastFrame > 34_000_000) slow++;
        }
        lastFrame = now;
        work(s, now + Config.bootFrameBudgetMs * 500_000L);
    }

    private static void work(SplitLoad s, long until) {
        do {
            Runnable r = s.steps.poll();
            if (r == null) return;
            step(r);
        } while (split == s && System.nanoTime() < until);
    }

    private static void step(Runnable r) {
        long t = System.nanoTime();
        working = true;
        try {
            r.run();
        } finally {
            working = false;
        }
        t = System.nanoTime() - t;
    }

    /** The wait at the end of a frame (menus run at 60 frames a second) while something loads. True: do not wait any longer. */
    public static boolean idle(Minecraft mc, int limit) {
        if (split == null && !loading(mc) || !Feature.BOOT_SPLIT.on()) return false;
        if (!pump(mc, FramerateLimiter.lastFrameTime + 1_000_000_000L / limit - 600_000)) return false;
        FramerateLimiter.lastFrameTime = System.nanoTime();
        return true;
    }

    private static boolean loading(Minecraft mc) {
        return mc.gui.overlay() instanceof LoadingOverlay o && o.fadeOutStart == -1;
    }

    /**
     * Waits until the given time ({@code System.nanoTime}) and does meanwhile what comes in for the game thread, instead of at the next frame.
     * True, at once: what the loading screen waits for is there, the next frame can show the title.
     */
    public static boolean pump(Minecraft mc, long until) {
        SplitLoad s = split;
        LoadingOverlay o = loading(mc) ? (LoadingOverlay) mc.gui.overlay() : null;
        for (long left; (left = until - System.nanoTime()) > 0; ) {
            if (o != null && o.reload.isDone()) return true;
            if (mc.getPendingTasksCount() > 0) {
                mc.runAllTasks();
                continue;
            }
            Runnable r = s != null && split == s && s.open() && left > 2_500_000 ? s.steps.poll() : null;
            if (r != null) step(r);
            else LockSupport.parkNanos(Math.min(left, 1_000_000));
        }
        return o != null && o.reload.isDone();
    }

    /** The game thread waits for something else (a world being opened): one piece of the second part meanwhile. False: there is none. */
    public static boolean oneStep(Object waiting) {
        SplitLoad s = split;
        if (s == null || working || !(waiting instanceof Minecraft) || !s.open()) return false;
        Runnable r = s.steps.poll();
        if (r != null) step(r);
        return r != null;
    }

    // ---- who needs the second part

    /** Before anything of the second part is used: finished now if it is not there yet. */
    public static void need() {
        if (pending) rest();
    }

    private static void rest() {
        SplitLoad s = split;
        Minecraft mc = Minecraft.getInstance();
        if (s == null || working || !mc.isSameThread() || !s.open()) return;
        long t = System.nanoTime();
        while (split == s) {
            Runnable r = s.steps.poll();
            if (r != null) step(r);
            else LockSupport.parkNanos(200_000);
        }
        waited += System.nanoTime() - t;
        Log.info(String.format(java.util.Locale.ROOT, "Waited %.0f ms for the rest of the resources", (System.nanoTime() - t) / 1e6));
        if (failed && mc.gui.overlay() instanceof LoadingOverlay o) {
            failed = false;
            mc.managedBlock(o.reload::isDone);
        }
    }

    /** Another reload is asked for. One that repairs a failed load takes this one's place at once. */
    public static void reload(boolean recovery) {
        SplitLoad s = split;
        if (s != null) {
            if (recovery || !s.open()) drop(s);
            else need();
        }
        s = stopped;   // the new one frees what the old one's threads may still read
        stopped = null;
        if (s != null) s.quiet();
    }

    /** The game closes. */
    public static void close() {
        SplitLoad s = split;
        if (s == null) return;
        drop(s);
        remember(BootState::clearPending);
    }

    private static CompletableFuture<?> file = CompletableFuture.completedFuture(null);

    /** Written on another thread, one after the other; the game waits for these threads when it closes. */
    private static void remember(Runnable r) {
        file = file.thenRunAsync(r, Util.ioPool());
    }
}
