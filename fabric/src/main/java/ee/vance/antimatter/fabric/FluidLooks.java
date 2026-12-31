package ee.vance.antimatter.fabric;

import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderingRegistry;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;

/** What mods say about fluids through Fabric API. Only touched when that part of it is installed ({@link Meshes#FLUIDS}). */
public final class FluidLooks {
    private FluidLooks() {
    }

    /** No mod draws this fluid with code of its own. */
    public static boolean plain(Fluid f) {
        return FluidRenderingRegistry.getOverride(f) == null;
    }

    public static boolean overlay(Block b) {
        return FluidRenderingRegistry.isBlockTransparent(b);
    }
}
