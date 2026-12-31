package ee.vance.antimatter.frame;

import ee.vance.antimatter.boot.FirstUse;
import ee.vance.antimatter.boot.Settled;
import ee.vance.antimatter.gui.Prewarm;
import ee.vance.antimatter.modern.MovingBlocks;
import ee.vance.antimatter.modern.Occlusion;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** What is done ahead so that no single frame has to do it: shaders, the creative tabs, classes of things not seen yet. */
public final class Smooth {
    private Smooth() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> {
            Occlusion.warm();
            Settled.tick();
            FirstUse.tick();
            Prewarm.tick();
        });
    }

    public static String stats() {
        return Prewarm.stats() + "; " + FirstUse.stats() + "; " + MovingBlocks.stats();
    }
}
