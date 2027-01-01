package rip.antimatter.frame;

import rip.antimatter.boot.FirstUse;
import rip.antimatter.boot.Settled;
import rip.antimatter.gui.Prewarm;
import rip.antimatter.modern.MovingBlocks;
import rip.antimatter.modern.Occlusion;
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
