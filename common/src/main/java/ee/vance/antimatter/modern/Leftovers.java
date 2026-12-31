package ee.vance.antimatter.modern;

import com.mojang.renderpearl.backend.vulkan.Destroyable;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import ee.vance.antimatter.core.Log;
import org.lwjgl.util.vma.Vma;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Buffers, pictures, programs and time marks that exist on the graphics card. The game gives all of its own back before it lets go
 * of the card; what is still here then is ours (kept as long as the game runs) and is given back as well. A driver may
 * trip over objects that outlive their device.
 */
public final class Leftovers {
    private static final Set<Destroyable> ALIVE = ConcurrentHashMap.newKeySet();
    private static final List<Runnable> MORE = new ArrayList<>();

    private Leftovers() {
    }

    public static void made(Destroyable d) {
        ALIVE.add(d);
    }

    public static void gone(Destroyable d) {
        ALIVE.remove(d);
    }

    /** Something without an object of the game's: how it is given back. */
    static synchronized void later(Runnable r) {
        MORE.add(r);
    }

    /** The card has nothing left to do, and the device still exists. */
    public static synchronized void giveBack() {
        int n = MORE.size();
        for (Runnable r : MORE) one(r);
        MORE.clear();
        for (Destroyable d : List.copyOf(ALIVE)) {
            n++;
            one(() -> {
                if (d instanceof VulkanGpuBuffer.Direct b) for (; b.mappingRefCount > 0; b.mappingRefCount--) Vma.vmaUnmapMemory(b.device.vma(), b.vmaAllocation);
                d.destroy();
            });
        }
        ALIVE.clear();
        if (n > 0) Log.info("Graphics card: " + n + " things of ours given back");
    }

    private static void one(Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            Log.warn("Graphics card: something could not be given back: " + t);
        }
    }
}
