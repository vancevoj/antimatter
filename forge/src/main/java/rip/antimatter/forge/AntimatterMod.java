package rip.antimatter.forge;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;

/** Choose the frame target once Forge has discovered the complete mod list. */
@Mod(modid = "antimatter", name = "Antimatter", version = "0.6.5", clientSideOnly = true, acceptableRemoteVersions = "*", acceptedMinecraftVersions = "[1.12.2]")
public final class AntimatterMod {
    @Mod.EventHandler public void loaded(net.minecraftforge.fml.common.event.FMLLoadCompleteEvent event) {
        if (event.getSide().isClient()) Transformer.report();
    }
    @Mod.EventHandler public void prepare(FMLPreInitializationEvent event) {
        if (!event.getSide().isClient()) return;
        CorePlugin.checkDisplay();
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (net.minecraftforge.fml.common.ModContainer mod : net.minecraftforge.fml.common.Loader.instance().getModList())
        {
            ids.add(mod.getModId());
            rip.antimatter.bench.Edition.register(mod.getModId(), mod.getName(), mod.getVersion(), new java.util.HashSet<String>(mod.getOwnedPackages()));
        }
        rip.antimatter.core.Rivals.look(ids);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(this);
    }

    @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
    public void opened(net.minecraftforge.client.event.GuiOpenEvent event) {
        net.minecraft.client.gui.GuiScreen screen = event.getGui();
        net.minecraft.client.gui.GuiScreen next = rip.antimatter.early.RivalsNotice.before(screen, true);
        if (screen != next) event.setGui(next);
    }
}
