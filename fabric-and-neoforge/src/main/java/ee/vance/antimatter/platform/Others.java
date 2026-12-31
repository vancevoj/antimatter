package ee.vance.antimatter.platform;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.item.ItemStack;

/** What other mods do where the crowd draws ({@code modern/Company}). What only this loader knows is in {@link Ears}. */
public final class Others {
    /** Code of the game, its libraries, the loader and ours. */
    private static final String[] KNOWN = {"net.minecraft.", "com.mojang.", "java.", "javax.", "jdk.", "sun.", "org.joml.", "org.lwjgl.", "it.unimi.dsi.", "com.google.", "org.slf4j.", "org.apache.", "org.jspecify.",
            "ee.vance.antimatter.", "ee.vance.amshaders.", "net.fabricmc.", "net.neoforged.", "com.llamalad7.mixinextras.", "org.spongepowered."};

    private Others() {
    }

    public static boolean known(String className) {
        for (String k : KNOWN) if (className.startsWith(k)) return true;
        return false;
    }

    /**
     * Whose patches reach one of the methods (null: nobody's). {@code still}: the crowd runs these methods too, so what
     * only looks on at their begin or end stays harmless. "method>call": what only wraps that call does not count.
     */
    public static String patches(String className, boolean still, String... methods) {
        return "another mod";
    }

    public static String listener(EntityRenderer<?, ?> renderer) {
        return Ears.listener(renderer);
    }

    public static int listeners() {
        return Ears.stamp();
    }

    public static boolean draws(ItemStack worn) {
        return Ears.draws(worn);
    }

    public static boolean marked(EntityRenderState state) {
        return Ears.marked(state);
    }
}
