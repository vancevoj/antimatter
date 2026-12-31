package ee.vance.antimatter.gui;

import ee.vance.antimatter.boot.Settled;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.core.Solo;
import ee.vance.antimatter.mixin.prewarm.TabsAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * ui.prewarm: the first press of E in creative fills the lists of all tabs, every item of the game, in one frame that lasts
 * a third of a second. Another core does that once the world around a creative player stands, through the very method the
 * screen goes through, with everything a loader has added to it; the screen then finds the lists made for its own arguments.
 * If it opens earlier it waits for the rest of the work. With other mods, whose own items join in from code nobody knows, the
 * game thread does it behind the loading screen, just as the screen would.
 */
public final class Prewarm {
    private static CompletableFuture<CreativeModeTab.ItemDisplayParameters> building;
    /** What was asked last: the same is never made twice, also when a screen asked with something else meanwhile. */
    private static CreativeModeTab.ItemDisplayParameters asked;
    private static int tick, times;
    private static long lastNs;

    private Prewarm() {
    }

    /** Every client tick. */
    public static void tick() {
        try {
            if (building != null) {
                if (building.isDone()) finish();
            } else if (++tick % 10 == 0 && Feature.PREWARM.on() && Solo.alone()) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.level == null) asked = null; // lets go of the world that was left
                var want = Settled.now() && mc.gui.screen() == null && mc.player != null && mc.player.tickCount >= 5 ? wanted(mc) : null;
                if (want == null) return;
                asked = want;
                building = CompletableFuture.supplyAsync(() -> fill(want), work -> {
                    Thread t = new Thread(work, "Antimatter prefetch tabs");
                    t.setDaemon(true);
                    t.setPriority(Thread.MIN_PRIORITY);
                    t.start();
                });
            }
        } catch (Throwable t) {
            building = null;
            Guard.fail(Feature.PREWARM, t);
        }
    }

    /** Game thread, right before the loading screen closes: what the server says about the player is known by then. */
    public static void behindTheLoadingScreen() {
        if (!Feature.PREWARM.on() || Solo.alone()) return;
        try {
            var want = wanted(Minecraft.getInstance());
            if (want == null) return;
            long t = System.nanoTime();
            if (!CreativeModeTabs.tryRebuildTabContents(want.enabledFeatures(), want.hasPermissions(), want.holders())) return;
            search(want);
            lastNs = System.nanoTime() - t;
            made("behind the loading screen");
        } catch (Throwable t) {
            CreativeModeTabs.CACHED_PARAMETERS = null; // the screen makes them itself
            Guard.fail(Feature.PREWARM, t);
        }
    }

    /** What CreativeModeInventoryScreen would ask with; null when it will not be opened, or when the tabs are made for that already. */
    private static CreativeModeTab.ItemDisplayParameters wanted(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || p.connection == null || !p.hasInfiniteMaterials()) return null;
        var want = new CreativeModeTab.ItemDisplayParameters(p.connection.enabledFeatures(), p.canUseGameMasterBlocks() && mc.options.operatorItemsTab().get(), p.level().registryAccess());
        return same(asked, want) || same(CreativeModeTabs.CACHED_PARAMETERS, want) ? null : want;
    }

    private static boolean same(CreativeModeTab.ItemDisplayParameters a, CreativeModeTab.ItemDisplayParameters b) {
        return a != null && !a.needsUpdate(b.enabledFeatures(), b.hasPermissions(), b.holders());
    }

    private static CreativeModeTab.ItemDisplayParameters fill(CreativeModeTab.ItemDisplayParameters with) {
        long t = System.nanoTime();
        TabsAccess.antimatter$buildAll(with);
        lastNs = System.nanoTime() - t;
        return with;
    }

    /** Game thread: the lists are ready (waits if they are not). Also asked before the game looks whether it has to make them. */
    public static void finish() {
        CompletableFuture<CreativeModeTab.ItemDisplayParameters> b = building;
        if (b == null || !Minecraft.getInstance().isSameThread()) return;
        building = null;
        try {
            CreativeModeTab.ItemDisplayParameters made = b.join();
            CreativeModeTabs.CACHED_PARAMETERS = made;
            search(made);
            made("on another core");
        } catch (Throwable t) {
            CreativeModeTabs.CACHED_PARAMETERS = null; // the game makes them itself
            Log.warn("Creative tabs could not be prepared: " + t);
            Guard.fail(Feature.PREWARM, t);
        }
    }

    private static void made(String where) {
        times++;
        Log.info(String.format(Locale.ROOT, "Creative tabs prepared in %.0f ms %s", lastNs / 1e6, where));
    }

    /** The search goes through the new lists, as the screen has it done. */
    private static void search(CreativeModeTab.ItemDisplayParameters made) {
        ClientPacketListener c = Minecraft.getInstance().getConnection();
        if (c == null) return;
        List<ItemStack> items = List.copyOf(CreativeModeTabs.searchTab().getDisplayItems());
        c.searchTrees().updateCreativeTooltips(made.holders(), items);
        c.searchTrees().updateCreativeTags(items);
    }

    public static String stats() {
        return "Prepared menus: " + (!Feature.PREWARM.on() ? "off" : times == 0 ? "nothing yet" : String.format(Locale.ROOT, "creative tabs %d times, last %.0f ms %s", times, lastNs / 1e6, Solo.alone() ? "on another core" : "behind the loading screen"));
    }
}
