package ee.vance.antimatter.gui;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.multiplayer.SessionSearchTrees;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.List;

/**
 * Work a screen does on its first open, done while the world is still loading ({@code ui.prewarm}).
 *
 * <p>Creative inventory: its constructor builds the item list of every tab (every item of every mod, through each
 * mod's tab event) and hands the tabs with a search bar to the search trees, on the render thread, the first time it
 * opens: the one long frame of pressing E in a modded pack. For a creative player this runs during the "loading
 * terrain" screen instead, with the same arguments the screen would pass and the same code the screen runs, so the
 * screen later finds the tabs built for exactly those arguments and skips it (as on any later open in vanilla). If the
 * arguments change before the first open (game mode, permissions, the operator tab option), the screen rebuilds as
 * vanilla would.
 */
public final class Prewarm {
    private static boolean creativeDone;
    public static long creativeNs = -1;

    private Prewarm() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> tick());
        // The loading screen can open after the last client tick and close before the next one.
        // Wait for its first draw so the player and game mode are ready and the initial mesh can already be in flight.
        NeoForge.EVENT_BUS.addListener(ScreenEvent.Render.Post.class, e -> {
            if (!creativeDone && e.getScreen() instanceof ReceivingLevelScreen && Feature.PREWARM.on()) {
                prepare(Minecraft.getInstance());
            }
        });
    }

    private static int worldTicks = -1;

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ee.vance.antimatter.early.GcHistory.inWorld(mc.level != null && mc.screen == null);
        if (mc.level == null) {
            creativeDone = false; // a new world or server: its items and permissions may differ
            if (worldTicks > 0) {
                ee.vance.antimatter.boot.cache.Prefetch.saveWorld(); // left the world: its classes go to the next launch
                ee.vance.antimatter.early.GcHistory.save();
            }
            worldTicks = -1;
            return;
        }
        ee.vance.antimatter.boot.cache.Prefetch.sawWorld = true;
        if (++worldTicks == 6000) {
            ee.vance.antimatter.boot.cache.Prefetch.saveWorld(); // five minutes in: the classes a world needs are in
            ee.vance.antimatter.early.GcHistory.save();
        }
    }

    private static void prepare(Minecraft mc) {
        if (mc.level == null || !(mc.screen instanceof ReceivingLevelScreen)) {
            return;
        }
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null || p.connection == null) {
            return;
        }
        if (!mc.gameMode.hasInfiniteItems() || !p.getAbilities().instabuild) {
            return;
        }
        creativeDone = true;
        try {
            long t0 = System.nanoTime();
            boolean permissions = p.canUseGameMasterBlocks() && mc.options.operatorItemsTab().get();
            var registries = p.level().registryAccess();
            // Use the same cache key as CreativeModeInventoryScreen.tryRebuildTabContents.
            if (CreativeModeTabs.tryRebuildTabContents(p.connection.enabledFeatures(), permissions, registries)) {
                SessionSearchTrees trees = p.connection.searchTrees();
                for (CreativeModeTab tab : CreativeModeTabs.allTabs()) {
                    if (tab.antimatter$hasSearchBar()) {
                        List<ItemStack> list = List.copyOf(tab.getDisplayItems());
                        trees.updateCreativeTooltips(registries, list, net.neoforged.neoforge.client.CreativeModeTabSearchRegistry.getNameSearchKey(tab));
                        trees.updateCreativeTags(list, net.neoforged.neoforge.client.CreativeModeTabSearchRegistry.getTagSearchKey(tab));
                    }
                }
            }
            creativeNs = System.nanoTime() - t0;
            Log.info(String.format("Prewarm: creative tabs built while the world loads (%.1f ms)", creativeNs / 1e6));
        } catch (Throwable t) {
            Guard.fail(Feature.PREWARM, t);
        }
    }

    public static String stats() {
        return "Prewarm: " + (!Feature.PREWARM.on() ? "off" : creativeNs < 0 ? "nothing yet" : String.format("creative tabs built during the join (%.1f ms)", creativeNs / 1e6));
    }
}
