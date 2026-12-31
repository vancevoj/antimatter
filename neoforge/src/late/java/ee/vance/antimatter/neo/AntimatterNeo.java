package ee.vance.antimatter.neo;

import ee.vance.antimatter.client.SettingsScreen;
import ee.vance.antimatter.events.FastBus;
import ee.vance.antimatter.start.StartHand;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.internal.BrandingControl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** For the player's game only: on a dedicated server Antimatter stays out. NeoForge wants a class per mod. What Antimatter does hangs on its patches; here are the button in the list of mods and what works on NeoForge itself. */
@Mod(value = "antimatter", dist = Dist.CLIENT)
public final class AntimatterNeo {
    public AntimatterNeo(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, before) -> SettingsScreen.video(before));
        FastBus.init();
        StartHand.lines = () -> {   // the next start's first picture says what this title says
            List<String> left = new ArrayList<>();
            BrandingControl.forEachLine(true, true, (i, text) -> left.add(text));
            return Map.of("left", left);
        };
    }
}
