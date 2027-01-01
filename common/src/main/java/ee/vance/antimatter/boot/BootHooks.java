package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;

/** Per frame checks on the client: title screen reached, world playable. */
public final class BootHooks {
    private static boolean titleSeen;
    private static boolean fullSeen;

    private BootHooks() {
    }

    public static void frame(Minecraft mc) {
        if (!titleSeen && mc.getOverlay() == null && mc.screen instanceof TitleScreen) {
            titleSeen = true;
            BootClock.mark("title");
            if (Feature.BOOT_PROBE.on()) {
                ProcessHandle.current().info().totalCpuDuration().ifPresent(d ->
                        ee.vance.antimatter.core.Log.info(String.format("boot process CPU at title %.1f s", d.toMillis() / 1000.0)));
            }
        }
        if (titleSeen && !fullSeen && !Deferred.pending()) {
            // Without the two-phase load (or once it is done) the title screen means everything is loaded.
            fullSeen = true;
            BootClock.mark("loaded.full");
        }
        if (!Feature.BOOT_PROBE.on()) {
            return;
        }
        if (mc.level != null && mc.player != null && mc.screen == null && !BootClock.worldHas("playable") && BootClock.worldElapsed() >= 0
                && BootClock.worldHas("client.levelReady")) {
            BootClock.world("playable");
        }
        ee.vance.antimatter.join.JoinProbe.frameStart(mc);
    }
}
