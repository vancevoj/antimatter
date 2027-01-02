package rip.antimatter.neo;

import rip.antimatter.client.SettingsScreen;
import rip.antimatter.events.FastBus;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;


/** For the player's game only: on a dedicated server Antimatter stays out. NeoForge wants a class per mod. What Antimatter does hangs on its patches; here are the button in the list of mods and what works on NeoForge itself. */
@Mod(value = "antimatter", dist = Dist.CLIENT)
public final class AntimatterNeo {
    public AntimatterNeo(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, before) -> SettingsScreen.video(before));
        FastBus.init();
    }
}
