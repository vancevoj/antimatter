package ee.vance.antimatter.join;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.joinexit.ClientPacketListenerExitAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.multiplayer.LevelLoadStatusManager;

/**
 * The "Loading terrain" screen closes on the first frame after the player's section is meshed, instead of on the
 * next client tick (up to 50 ms later, 25 ms on average, on every join, respawn and dimension change).
 *
 * <p>Vanilla checks the exit condition (player section meshed, or the player outside the build height, a spectator
 * or dead) in the 20 Hz client tick: the network tick moves the status manager to ready, then the screen's tick
 * closes itself. Here the same two steps run at the start of each frame as well: the status manager's own
 * {@code tick()} (a pure check of that condition) and, when it says ready, the screen's own {@code onClose()}.
 * Only for vanilla's screen class; a mod's own transition screen keeps its tick.
 */
public final class JoinExit {
    private static int early;

    private JoinExit() {
    }

    public static void frame(Minecraft mc) {
        if (!Feature.JOIN_EXIT.on()) {
            return;
        }
        try {
            if (mc.screen == null || mc.screen.getClass() != ReceivingLevelScreen.class || mc.getConnection() == null || mc.level == null) {
                return;
            }
            LevelLoadStatusManager m = ((ClientPacketListenerExitAccessor) mc.getConnection()).antimatter$levelLoadStatusManager();
            if (m == null) {
                return;
            }
            if (!m.levelReady()) {
                m.tick();
            }
            if (m.levelReady()) {
                early++;
                mc.screen.onClose();
            }
        } catch (Throwable t) {
            Guard.fail(Feature.JOIN_EXIT, t);
        }
    }

    public static String report() {
        return "Loading terrain closed at frame start: " + early + " times" + (Feature.JOIN_EXIT.on() ? "" : " (off)");
    }
}
