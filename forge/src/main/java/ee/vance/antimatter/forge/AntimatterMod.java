package ee.vance.antimatter.forge;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;

/** This FML predates clientSideOnly. CorePlugin installs code exclusively on the client.
 * This entry in the mod list requires nothing on the other end. */
@Mod(modid = "antimatter", name = "Antimatter", version = "0.6.3",
        acceptableRemoteVersions = "*", acceptedMinecraftVersions = "[1.7.10]")
public final class AntimatterMod {
    @Mod.EventHandler public void prepare(FMLPreInitializationEvent event) {
        if (event.getSide().isClient()) CorePlugin.checkDisplay();
    }
}
