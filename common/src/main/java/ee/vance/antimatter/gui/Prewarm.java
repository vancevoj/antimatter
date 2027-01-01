package ee.vance.antimatter.gui;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;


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
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> {
            if (Minecraft.getInstance().level == null) creativeDone = false;
            else loaded();
        });
    }

    public static void loaded() {
        if (!creativeDone && Feature.PREWARM.on()) prepare(Minecraft.getInstance());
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
            // 1.20.1 publishes its search tree contents from the tabs themselves.
            CreativeModeTabs.tryRebuildTabContents(p.connection.enabledFeatures(), permissions, registries);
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
