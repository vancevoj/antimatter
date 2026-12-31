package ee.vance.antimatter.platform;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.item.ItemStack;

/** What other mods do where the crowd draws ({@code modern/Company}). This edition: there are none. */
public final class Others {
    private Others() {
    }

    /** Before any game class loads. */
    public static void install() {
    }

    /** Code of the game, its libraries, the loader or ours. */
    public static boolean known(String className) {
        return true;
    }

    /** Whose patches reach one of the methods (null: nobody's). {@code still}: the crowd runs these methods too, so what only looks on at their begin or end stays harmless. */
    public static String patches(String className, boolean still, String... methods) {
        return null;
    }

    /** Who wants to be asked on the game thread whenever something like this is drawn (null: nobody). */
    public static String listener(EntityRenderer<?, ?> renderer) {
        return null;
    }

    /** Changes whenever somebody began or stopped to listen. */
    public static int listeners() {
        return 0;
    }

    /** An item that another mod draws or changes on somebody's body. */
    public static boolean draws(ItemStack worn) {
        return false;
    }

    /** Another mod left instructions in it that only the game's own way of drawing follows. */
    public static boolean marked(EntityRenderState state) {
        return false;
    }
}
