package ee.vance.antimatter.client;

import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.machine.Machine;
import ee.vance.antimatter.memory.MemoryFull;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

/** The game is out of memory ({@link MemoryFull}): says so once, above whatever is on the screen, and what helps. */
public final class MemoryNotice {
    private static boolean said;

    private MemoryNotice() {
    }

    /** Any thread. */
    public static synchronized void full() {
        if (said) return;
        said = true;
        long max = Runtime.getRuntime().maxMemory();
        int gb = (int) Math.round(max / 1073741824.), better = MemoryFull.better(max, Machine.TOTAL_RAM);
        Log.warn("Minecraft is out of memory: all " + gb + " GB are in use and every cleanup frees next to nothing, so frames come seconds apart. "
                + (better > 0 ? "Allow it " + better + " GB in the launcher." : "This computer has no room for more: close other programs or remove some mods."));
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        Component text = better > 0 ? Component.translatable("antimatter.memory.text", gb, better) : Component.translatable("antimatter.memory.noRoom", gb);
        mc.execute(() -> mc.getToasts().addToast(SystemToast.multiline(mc, SystemToast.SystemToastIds.PERIODIC_NOTIFICATION, Component.translatable("antimatter.memory.title"), text)));
    }
}
