package rip.antimatter.early;

import rip.antimatter.gui.VideoSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.resources.I18n;
import java.nio.file.Files;
import java.nio.file.Path;

/** Only the client chooses a save or a server. Anything queued during startup runs at most once. */
public final class MenuRoutes {
    public interface FirstTitle {
        void am$continueTitle(String words, int ticks);
    }
    public interface Controls {
        java.util.List<GuiButton> am$buttons();
        void am$press(GuiButton button);
        void am$click(int x, int y) throws java.io.IOException;
    }
    private MenuRoutes() {}

    public static void ready(Minecraft mc) {
        Nav nav = Instant.take();
        Instant.gameClick = () -> new GuiButton(-1, 0, 0, "").playPressSound(mc.getSoundHandler());
        rip.antimatter.shading.Shortcuts.add(mc.gameSettings);
        G1Room.apply();
        Goals.load();
        Say.language(mc.gameSettings.language);
        Tint.saved(rip.antimatter.core.Config.text(Tint.KEY, ""));
        if (nav != null) GameOptions.apply(nav, true);
        GameOptions.flush();
        if (Instant.quit() && (!Instant.loader() || !"quit".equals(Instant.pressed()))) { mc.shutdown(); return; }
        if (nav == null || !(mc.currentScreen instanceof GuiMainMenu)) return;
        GuiScreen main = mc.currentScreen;
        if (Instant.loader()) {
            // Forge can leave texturing off after its splash even when the
            // game still has it marked on. The panorama is the first draw.
            net.minecraft.client.renderer.GlStateManager.enableTexture2D();
            GameFont.sync();
            org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
        }
        if (main instanceof FirstTitle && nav.vt.splash != null) {
            String words = mc.gameSettings.resourcePacks.isEmpty() ? nav.vt.splash : "";
            ((FirstTitle) main).am$continueTitle(words, Math.round(Instant.spin() * 10));
        }
        GuiOptions options = new GuiOptions(main, mc.gameSettings);
        String action = nav.queuedAction;
        String path = nav.queuedPath == null ? nav.path() : nav.queuedPath;
        String key = nav.queuedClick;
        String arg = nav.queuedArg;
        if (action != null && nav.active()) nav.back();
        nav.unqueue();
        if (LiveButtons.restore(mc, main, nav, path, key, action)) return;
        if ("world".equals(action) && arg != null) {
            Path saves = Instant.gameDir().resolve("saves");
            Path world = saves.resolve(arg).normalize();
            if (saves.equals(world.getParent()) && Files.isRegularFile(world.resolve("level.dat"))) {
                mc.launchIntegratedServer(arg, arg, null);
                return;
            }
        }
        if (("server".equals(action) || "direct".equals(action)) && arg != null && !arg.isEmpty()) {
            mc.displayGuiScreen(new GuiConnecting(new GuiMultiplayer(main), mc, new ServerData(arg, arg, false)));
            return;
        }
        if ("selectWorld.create".equals(key)) {
            mc.displayGuiScreen(new GuiCreateWorld(new GuiWorldSelection(main)));
            return;
        }
        if (path.endsWith("video")) {
            GuiScreen video = new VideoSettings(options, nav);
            if (key != null) open(mc, video, key);
            else mc.displayGuiScreen(video);
        } else if (path.contains("onboarding") || path.endsWith("accessibility") || path.endsWith("online") || path.endsWith("chat")) {
            mc.displayGuiScreen(new MenuScreen(main, nav));
        } else if ("options.resourcepack".equals(key)) mc.displayGuiScreen(new GuiScreenResourcePacks(options));
        else if ("Shader Packs...".equals(key)) open(mc, options, key);
        else if ("Antimatter Capes...".equals(key)) open(mc, new GuiCustomizeSkin(options), key);
        else if (path.startsWith("singleplayer")) mc.displayGuiScreen(new GuiWorldSelection(main));
        else if (path.startsWith("multiplayer")) mc.displayGuiScreen(new GuiMultiplayer(main));
        else if (path.endsWith("language")) mc.displayGuiScreen(new GuiLanguage(path.startsWith("options") ? options : main, mc.gameSettings, mc.getLanguageManager()));
        else if (path.endsWith("controls") || path.endsWith("mouse")) mc.displayGuiScreen(new GuiControls(options, mc.gameSettings));
        else if (path.endsWith("sound")) mc.displayGuiScreen(new GuiScreenOptionsSounds(options, mc.gameSettings));
        else if (path.endsWith("skin")) mc.displayGuiScreen(new GuiCustomizeSkin(options));
        else if (path.startsWith("options")) mc.displayGuiScreen(options);
        else if ("realms".equals(action) || "mods".equals(action)) {
            Controls buttons = (Controls) main;
            for (GuiButton b : buttons.am$buttons()) if (b.id == ("mods".equals(action) ? 6 : 14) && b.enabled) {
                buttons.am$press(b);
                return;
            }
        }
        if (nav != null) Instant.log("restored " + path);
    }

    static void open(Minecraft mc, GuiScreen parent, String key) {
        if ("Antimatter Capes...".equals(key)) {
            mc.displayGuiScreen(new rip.antimatter.capes.CapeScreen(parent, null));
            return;
        }
        if (VideoTabs.BENCHMARK.equals(key)) {
            mc.displayGuiScreen(rip.antimatter.client.BenchmarkScreen.start(parent, null));
            return;
        }
        if (key != null && key.startsWith("number:")) {
            for (rip.antimatter.core.Config.Limit t : rip.antimatter.core.Config.limits()) {
                if (!t.key.equals(key.substring(7))) continue;
                mc.displayGuiScreen(new NumberSettingScreen(parent, t));
                return;
            }
        }
        if ("Shader Packs...".equals(key)) {
            Object screen = rip.antimatter.shading.Shaders.screen(parent);
            if (screen instanceof GuiScreen) {
                mc.displayGuiScreen((GuiScreen) screen);
                return;
            }
        }
        mc.displayGuiScreen(parent);
    }
}
