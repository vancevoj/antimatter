package ee.vance.antimatter.modern;

import com.mojang.renderpearl.backend.vulkan.VulkanFeatureSets;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import com.mojang.renderpearl.backend.vulkan.init.VulkanFeature;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.Set;

/** Draws of land whose number of commands the graphics card itself wrote down (Occlusion). On OpenGL the buffers are its names for them. */
public final class CountedDraws {
    /** Asked for when the game opens the graphics card, where it is there (CountFeatureMixin). */
    public static final FeatureSet FEATURE = new FeatureSet("Draw counts from memory", Set.of(), Set.of(new VulkanFeature(VulkanFeatureSets.VK12_FEATURES_STRUCT, "drawIndirectCount")));
    private static long commands, numbers;
    private static Long2IntOpenHashMap places;

    private CountedDraws() {
    }

    static void set(long commandBuffer, Long2IntOpenHashMap at, long numberBuffer) {
        commands = commandBuffer;
        places = at;
        numbers = numberBuffer;
    }

    /** Where the number of commands of this draw stands, or -1: the draw says it itself. */
    public static long at(long buffer, long offset) {
        if (buffer != commands || buffer == 0) return -1;
        int i = places.getOrDefault(offset, -1);
        return i < 0 ? -1 : i * 4L;
    }

    public static long numbers() {
        return numbers;
    }
}
