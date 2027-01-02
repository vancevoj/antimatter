package rip.antimatter.forge;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;

/** This FML predates clientSideOnly. CorePlugin installs code exclusively on the client.
 * This entry in the mod list requires nothing on the other end. */
@Mod(modid = "antimatter", name = "Antimatter", version = "0.6.5",
        acceptableRemoteVersions = "*", acceptedMinecraftVersions = "[1.7.10]")
public final class AntimatterMod {
    @Mod.EventHandler public void loaded(cpw.mods.fml.common.event.FMLLoadCompleteEvent event) {
        if (event.getSide().isClient()) Transformer.report();
    }
    @Mod.EventHandler public void prepare(FMLPreInitializationEvent event) {
        if (!event.getSide().isClient()) return;
        CorePlugin.checkDisplay();
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (cpw.mods.fml.common.ModContainer mod : cpw.mods.fml.common.Loader.instance().getModList())
        {
            ids.add(mod.getModId());
            rip.antimatter.bench.Edition.register(mod.getModId(), mod.getName(), mod.getVersion(), new java.util.HashSet<String>(mod.getOwnedPackages()));
        }
        rip.antimatter.core.Rivals.look(ids);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(this);
    }

    @cpw.mods.fml.common.eventhandler.SubscribeEvent
    public void debug(net.minecraftforge.client.event.RenderGameOverlayEvent.Text event) {
        rip.antimatter.early.F3Facts.append(event.right);
    }

    @cpw.mods.fml.common.eventhandler.SubscribeEvent
    public void opened(net.minecraftforge.client.event.GuiOpenEvent event) {
        net.minecraft.client.gui.GuiScreen screen = event.gui;
        net.minecraft.client.gui.GuiScreen next = rip.antimatter.early.RivalsNotice.before(screen, true);
        if (screen != next) event.gui = next;
    }
}
