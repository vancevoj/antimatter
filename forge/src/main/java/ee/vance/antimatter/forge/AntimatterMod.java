package ee.vance.antimatter.forge;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;

/** Choose the frame target once Forge has discovered the complete mod list. */
@Mod(modid = "antimatter", name = "Antimatter", version = "0.6.3", clientSideOnly = true, acceptableRemoteVersions = "*", acceptedMinecraftVersions = "[1.12.2]")
public final class AntimatterMod {
    @Mod.EventHandler public void prepare(FMLPreInitializationEvent event) {
        if (event.getSide().isClient()) CorePlugin.checkDisplay();
    }
}
