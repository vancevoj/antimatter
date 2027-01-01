package ee.vance.antimatter.memory;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Client trigger: the memory passes start once loading is over (no overlay, every boot phase done). */
public final class MemoryClient {
    private static boolean started;
    private static int lazyTick;

    private MemoryClient() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> {
            if (started) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            // Loading is over when the loading overlay is gone and a screen or a world is up (quick play goes
            // straight into a world without a title screen).
            if (!ee.vance.antimatter.boot.Deferred.pending() && mc.getOverlay() == null && (mc.screen != null || mc.level != null)) {
                started = true;
                ee.vance.antimatter.core.Log.info("Memory: load done (" + (mc.level != null ? "world" : "menu") + ")");
                MemStats.renderThread(Thread.currentThread());
                LoadWindow.closeLoading();
                Memory.runAsync("loaded");
                LazyModels.logLoaded();
                LazyModels.loadDone();
            }
        });
        // mem.lazyModels, ahead of need: chunks that arrive (their sections' block states), the open menu's slots and
        // the player's inventory are prepared on a background thread before they are drawn.
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.level.ChunkEvent.Load.class, e -> {
            if (!Feature.MEM_LAZY_MODELS.on() || !e.getLevel().isClientSide() || !(e.getChunk() instanceof net.minecraft.world.level.chunk.LevelChunk c)) {
                return;
            }
            try {
                for (net.minecraft.world.level.chunk.LevelChunkSection sec : c.getSections()) {
                    if (sec != null && !sec.hasOnlyAir()) {
                        LazyModels.prepare(sec);
                    }
                }
            } catch (Throwable t) {
                ee.vance.antimatter.core.Guard.fail(Feature.MEM_LAZY_MODELS, t);
            }
        });
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> {
            if (!Feature.MEM_LAZY_MODELS.on() || ++lazyTick % 10 != 0) {
                return;
            }
            try {
                Minecraft mc = Minecraft.getInstance();
                if (mc.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> cs) {
                    for (net.minecraft.world.inventory.Slot slot : cs.getMenu().slots) {
                        LazyModels.prepare(slot.getItem().getItem());
                    }
                } else if (mc.player != null && lazyTick % 40 == 0) {
                    net.minecraft.world.entity.player.Inventory inv = mc.player.getInventory();
                    for (int i = 0; i < inv.getContainerSize(); i++) {
                        LazyModels.prepare(inv.getItem(i).getItem());
                    }
                }
            } catch (Throwable t) {
                ee.vance.antimatter.core.Guard.fail(Feature.MEM_LAZY_MODELS, t);
            }
        });
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, e -> {
            if (Feature.MEM_IDS.on()) {
                LoadWindow.openJoinFor(30);
            }
            if (Feature.MEM_JIJ.on()) {
                Memory.runAsync("world join");
            }
        });
    }
}
