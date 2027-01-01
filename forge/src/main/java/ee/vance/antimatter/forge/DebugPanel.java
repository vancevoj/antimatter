package ee.vance.antimatter.forge;

import ee.vance.antimatter.client.F3;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/** Forge draws the debug columns itself, bypassing DebugScreenOverlay.renderLines. */
@Mod.EventBusSubscriber(modid = "antimatter", value = Dist.CLIENT)
public final class DebugPanel {
    private DebugPanel() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void render(CustomizeGuiOverlayEvent.DebugText event) {
        List<String> right = event.getRight();
        List<String> drawn = F3.section(event.getGuiGraphics(), Minecraft.getInstance().font, right);
        if (drawn == right) return;
        // Keep the event's own list and every line contributed by other listeners.
        for (int i = 0; i < right.size(); i++) {
            if (drawn.get(i) != right.get(i)) right.set(i, drawn.get(i));
        }
    }
}
