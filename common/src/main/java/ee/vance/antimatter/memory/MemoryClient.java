package ee.vance.antimatter.memory;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.modern.Fog;
import ee.vance.antimatter.modern.Ready;
import ee.vance.antimatter.modern.SectionDraws;
import ee.vance.antimatter.modern.Unseen;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** The client says when loading is over: the tables that share equal shapes and names are dropped then and cost nothing while playing. */
public final class MemoryClient {
    private static boolean started;
    /** Ticks since the last world was left, -1: none to clear away. */
    private static int gone = -1;

    private MemoryClient() {
    }

    private static void forgetWorld() {
        SectionDraws.forget(); // Clearing the renderer's sections queued those same sections for inspection again.
        Ready.forget();
        Fog.forget();
        Unseen.forget();
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null) gone = 0;
            else if (gone >= 0 && ++gone > 20) {
                // The game clears the land of a world away when the NEXT one is drawn: until then the title screen kept the finished
                // sections, their blocks with contents and through them the whole world, and the graphics card kept the land.
                gone = -1;
                if (Feature.MEM_LEFT_WORLD.on()) {
                    mc.levelRenderer.resetLevelRenderData();
                    mc.gameRenderer.gameRenderState().levelRenderState.reset(); // the sections that waited to be built, the last entities
                    forgetWorld();
                }
            }
            if (started || mc.gui.overlay() != null || mc.gui.screen() == null && mc.level == null) return;
            started = true;
            Log.info("Memory: load done (" + (mc.level != null ? "world" : "menu") + ")");
            MemStats.renderThread(Thread.currentThread());
            LoadWindow.closeLoading();
        });
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, e -> {
            if (Feature.MEM_IDS.on()) LoadWindow.openJoinFor(30);
        });
    }
}
