package ee.vance.antimatter.boot;

import com.mojang.blaze3d.platform.Window;
import static ee.vance.antimatter.boot.InstantHome.*;
import ee.vance.antimatter.early.Instant;
import ee.vance.antimatter.early.InstantWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.lwjgl.glfw.GLFW;

/** Keep the first menu in its original window as the game starts rendering. */
public final class InstantDisplay {

    private InstantDisplay() { }

    public static void window(Window w) {
        if (!InstantWindow.showing()) return;
        InstantWindow.picture(0, w.getWidth(), w.getHeight(), w.getScreenWidth(), w.getScreenHeight(), -1, -1);
        GLFW.glfwSwapBuffers(w.getWindow());
    }

    public static void overlay(Minecraft mc) {
        if (passed || !InstantWindow.showing() || mc.level != null) return;
        Window w = mc.getWindow();
        InstantWindow.picture(mc.getMainRenderTarget().frameBufferId, w.getWidth(), w.getHeight(),
                w.getScreenWidth(), w.getScreenHeight(), mc.mouseHandler.xpos(), mc.mouseHandler.ypos());
    }

    public static void frame(Minecraft mc) {
        if (!passed && mc.getOverlay() == null && (mc.screen != null || mc.level != null)) {
            passed = true;
            if (InstantWindow.started()) {
                pictures = InstantWindow.frames();
                Instant.NavHandOver h = Instant.navHandOver();
                boolean welcome = InstantWindow.finishedWelcome();
                if (mc.screen instanceof TitleScreen && h == null) {
                    Window w = mc.getWindow();
                    InstantWindow.comparePack(mc.getMainRenderTarget().frameBufferId, w.getWidth(), w.getHeight(),
                            w.getScreenWidth(), w.getScreenHeight(), mc.mouseHandler.xpos(), mc.mouseHandler.ypos());
                }
                InstantWindow.done();
                if (welcome && mc.screen instanceof AccessibilityOnboardingScreen) {
                    mc.options.onboardAccessibility = false;
                    mc.options.save();
                    mc.setScreen(new TitleScreen());
                }
                if (mc.screen instanceof TitleScreen) InstantNavHandOver.start(mc, mc.screen, h);
            }
        }
        if (passed) InstantNavHandOver.tick(mc);
    }
}
