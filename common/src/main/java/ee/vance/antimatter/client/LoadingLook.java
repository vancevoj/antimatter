package ee.vance.antimatter.client;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.Glow;
import ee.vance.antimatter.early.GlowLoading;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LoadingOverlay;

import java.util.Set;

/** Puts {@link GlowLoading} into the game's loading screen. When it goes and how it fades stays the game's. Render thread. */
public final class LoadingLook {
    public static final int BLACK = 0xFF000000;
    /** What makes the picture there. */
    private static final Set<String> DRAWN = Set.of("extractRenderState", "extractProgressBar", "<clinit>");
    private static Boolean free;

    private LoadingLook() {
    }

    /** Not when another mod draws into this screen: then it stays as that mod wants it. */
    public static boolean on() {
        if (!Config.loadingScreen) return false;
        if (free == null) free = free();
        return free;
    }

    private static boolean free() {
        String canvas = GuiGraphicsExtractor.class.getName().replace('.', '/');
        try {
            for (var hit : ForeignPatches.hits(LoadingOverlay.class.getName(), DRAWN)) {
                if (hit.boundaryOnly() && !hit.cancellable() && !hit.desc().contains(canvas)) continue;   // it only wants to know when
                Log.info("The loading screen stays Minecraft's: " + hit + " changes it");
                return false;
            }
        } catch (Throwable t) {
            Log.error("The loading screen stays Minecraft's", t);
            return false;
        }
        return true;
    }

    /** All of it is one piece of the frame, one draw. */
    public static void draw(GlowLoading look, GuiGraphicsExtractor g, float progress, float alpha) {
        try {
            Glow.Canvas c = GlowUi.over(g);
            look.draw(c, g.guiWidth(), g.guiHeight(), progress, alpha, Minecraft.getInstance().options.hideLightningFlash().get());
            GlowUi.flush(c);
        } catch (RuntimeException e) {
            free = false;
            Log.error("The loading screen stays Minecraft's", e);
        }
    }
}
