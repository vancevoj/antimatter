package ee.vance.antimatter.join;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;

/**
 * The "Loading terrain" screen closes on the first frame after the player's section is meshed, instead of on the next
 * client tick. In this version the screen checks that by itself in its tick, once it has seen the chunks arrive; the
 * same tick runs at the start of each frame from then on. It only looks and closes.
 */
public final class JoinExit {
    private static int early;

    private JoinExit() {
    }

    public static void frame(Minecraft mc) {
        if (!Feature.JOIN_EXIT.on()) return;
        try {
            if (mc.screen == null || mc.screen.getClass() != ReceivingLevelScreen.class || mc.player == null || mc.level == null) return;
            ReceivingLevelScreen waiting = (ReceivingLevelScreen) mc.screen;
            if (!waiting.oneTickSkipped) return;
            waiting.tick();
            if (mc.screen != waiting) early++;
        } catch (Throwable t) {
            Guard.fail(Feature.JOIN_EXIT, t);
        }
    }

    public static String report() {
        return "Loading terrain closed at frame start: " + early + " times" + (Feature.JOIN_EXIT.on() ? "" : " (off)");
    }
}
