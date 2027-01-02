package rip.antimatter.platform;

import rip.antimatter.neo.Listeners;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.item.ItemStack;

/** What only the loader knows about other mods and the drawing of entities. This one: NeoForge. */
final class Ears {
    private Ears() {
    }

    static String listener(EntityRenderer<?, ?> r) {
        return Listeners.listener(r, Others::known);
    }

    static int stamp() {
        return Listeners.stamp();
    }

    static boolean draws(ItemStack worn) {
        return Listeners.draws(worn, Others::known);
    }

    static boolean marked(EntityRenderState s) {
        return false; // this NeoForge has nothing of the kind
    }
}
