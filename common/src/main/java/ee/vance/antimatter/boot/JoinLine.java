package ee.vance.antimatter.boot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The second line on the world loading screens (connecting, preparing the world, receiving it) while a join started
 * during the background load waits for it: "Still loading the game" and how far the background load is, under the
 * screen's own text. Gone the moment everything is loaded.
 */
public final class JoinLine {
    private static float shown;

    private JoinLine() {
    }

    static void init() {
        // Need-time: a heavy background apply waits while the player uses the menus.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ScreenEvent.MouseButtonPressed.Pre.class, e -> NeedTime.input());
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ScreenEvent.KeyPressed.Pre.class, e -> NeedTime.input());
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ScreenEvent.Render.Post.class, e -> {
            try {
                Screen s = e.getScreen();
                if (s instanceof TitleScreen || s instanceof SelectWorldScreen || s instanceof JoinMultiplayerScreen) {
                    JoinGate.menu();
                    return;
                }
                if (JoinGate.on() && JoinGate.joining() && !(s instanceof FinishingLoadScreen)) {
                    draw(e.getGuiGraphics(), s);
                }
            } catch (Throwable t) {
                ee.vance.antimatter.core.Guard.fail(ee.vance.antimatter.core.Feature.BOOT_JOIN, t);
            }
        });
    }

    static void draw(GuiGraphics g, Screen s) {
        // The same value as the white bar at the bottom: weighted by the last launch's timeline when the instant home
        // screen has one, else the background tasks done so far.
        float t = InstantHome.bar();
        float p = t >= 0 ? t : Deferred.progress();
        shown = t >= 0 ? Math.max(shown, p) : Math.max(shown, shown + (p - shown) * 0.2f);
        float v = Math.min(1f, shown);
        Minecraft mc = Minecraft.getInstance();
        int cx = s.width / 2;
        // Under the screen's own status text: connect screens put theirs above the middle, the others in the middle.
        int y = s instanceof ConnectScreen ? s.height / 2 - 30 : s.height / 2 + 44;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.drawCenteredString(mc.font, Component.translatable("antimatter.boot.joinLine", Math.round(v * 100)), cx, y, 0xFFA0A0A0);
        int half = 50;
        LoadBar.band(g, cx - half, cx + half, y + 12, 1, false, 0x40FFFFFF);
        int w = Math.round(2 * half * v);
        if (w > 0) {
            LoadBar.band(g, cx - half, cx - half + w, y + 12, 1, false, 0xFFFFFFFF);
        }
        g.pose().popPose();
    }
}
