package rip.antimatter.early;

import java.io.IOException;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.client.settings.GameSettings;

/** The live side of the startup menu. Forge owns the buttons and decides what a press does. */
public final class LiveButtons {
    public interface Bounds {
        int am$width();
        int am$height();
    }

    private static boolean replay;
    private static Nav openingVideo;

    private LiveButtons() {}

    public static boolean replaying() { return replay; }
    public static Nav video() { return openingVideo; }

    private static String titleKey(GuiButton b) {
        if (b.id == 5 && b instanceof GuiButtonLanguage) return "language";
        if (b.getClass() != GuiButton.class) return null;
        switch (b.id) {
            case 0: return "options";
            case 1: return "singleplayer";
            case 2: return "multiplayer";
            case 4: return "quit";
            case 6: return "mods";
            case 14: return "realms";
            default: return null;
        }
    }

    private static String optionKey(GuiButton b) {
        if (b instanceof GuiOptionSlider && b.id == GameSettings.Options.FOV.ordinal()) return "option:options.fov";
        if (b.getClass() != GuiButton.class) return null;
        switch (b.id) {
            case 100: return "options.controls";
            case 101: return "options.video";
            case 102: return "options.language";
            case 103: return "options.chat";
            case 105: return "options.resourcepack";
            case 106: return "options.sounds";
            case 110: return "options.skinCustomisation";
            case 200: return "gui.done";
            default: return null;
        }
    }

    public static void remember(GuiScreen screen, List<GuiButton> buttons) {
        if (!Instant.loader() || !Instant.title()) return;
        boolean title = screen instanceof GuiMainMenu;
        if (!title && (!(screen instanceof GuiOptions) || Minecraft.getMinecraft().theWorld != null)) return;
        try {
            ButtonLayout layout = new ButtonLayout(screen.getClass().getName(), screen.width, screen.height);
            boolean custom = false;
            for (GuiButton b : buttons) {
                if (b == null || !b.visible || !(b instanceof Bounds)) continue;
                int w = ((Bounds) b).am$width(), h = ((Bounds) b).am$height();
                if (w < 1 || h < 1 || b.xPosition + w <= 0 || b.yPosition + h <= 0 || b.xPosition >= screen.width || b.yPosition >= screen.height) continue;
                String key = title ? titleKey(b) : optionKey(b);
                if (key == null) {
                    key = ButtonLayout.EXTRA + layout.items.size();
                    if (title || b.id != 104 && b.id != 107 && b.id != 8675309
                            && !(b instanceof GuiOptionButton)) custom = true;
                }
                String text = b.displayString == null ? "" : b.displayString;
                if (text.length() > 256) continue;
                layout.items.add(new ButtonLayout.Item(b.id, b.getClass().getName(), text,
                        b.xPosition, b.yPosition, w, h, b.enabled, key));
            }
            if (layout.items.isEmpty() || !title && !custom) ButtonLayout.clear(title);
            else layout.save(title);
        } catch (IOException | RuntimeException ignored) {
            Instant.log("Could not remember the title controls");
        }
    }

    /** Match against the new screen, including the class and the caption. Never replay an old mouse position. */
    static void press(GuiScreen screen, ButtonLayout layout, String key) {
        if (!(screen instanceof MenuRoutes.Controls)) return;
        if (layout != null && !layout.screen.equals(screen.getClass().getName())) return;
        ButtonLayout.Item expected = layout == null ? null : layout.find(key);
        if (layout != null && (expected == null || !expected.active)) return;
        GuiButton found = null;
        for (GuiButton b : ((MenuRoutes.Controls) screen).am$buttons()) {
            if (b == null || !b.enabled || !b.visible) continue;
            if (expected == null) {
                if (!key.equals(screen instanceof GuiMainMenu ? titleKey(b) : optionKey(b))) continue;
            } else if (b.id != expected.id || !expected.type.equals(b.getClass().getName())
                    || !expected.label.equals(b.displayString == null ? "" : b.displayString)) continue;
            if (found != null) return;
            found = b;
        }
        if (found != null) click(screen, found, expected);
    }

    public static void click(GuiScreen screen, GuiButton target) {
        click(screen, target, null);
    }

    private static void click(GuiScreen screen, GuiButton target, ButtonLayout.Item position) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != screen || replay || !target.enabled || !target.visible || !(target instanceof Bounds)) return;
        MenuRoutes.Controls controls = (MenuRoutes.Controls) screen;
        int w = ((Bounds) target).am$width(), h = ((Bounds) target).am$height();
        if (w <= 0 || h <= 0) return;
        int x = target.xPosition + (position == null ? w / 2 : position.offsetX(w));
        int y = target.yPosition + (position == null ? h / 2 : position.offsetY(h));
        if (x < 0 || y < 0 || x >= screen.width || y >= screen.height) return;
        for (GuiButton b : controls.am$buttons()) {
            if (b == null || b == target || !b.enabled || !b.visible || !(b instanceof Bounds)) continue;
            if (x >= b.xPosition && x < b.xPosition + ((Bounds) b).am$width()
                    && y >= b.yPosition && y < b.yPosition + ((Bounds) b).am$height()) return;
        }
        replay = true;
        try {
            controls.am$click(x, y);
        } catch (IOException failure) {
            Instant.log("The live menu could not open the selected button");
        } finally {
            replay = false;
        }
    }

    /** A cancelled event or a replacement screen always wins over our queued destination. */
    static boolean restore(Minecraft mc, GuiScreen main, Nav nav, String path, String key, String action) {
        String title = Instant.pressed();
        if (title == null || !Instant.loader() || path.isEmpty() && action == null && !Instant.quit()) return false;
        if (Instant.titleLayout == null && main.getClass() != GuiMainMenu.class) return true;
        press(main, Instant.titleLayout, title);
        GuiScreen next = mc.currentScreen;
        if (next == null || main == next) return true;
        if ("singleplayer".equals(title))
            return next.getClass() != GuiSelectWorld.class || key == null && action == null;
        if ("multiplayer".equals(title))
            return next.getClass() != GuiMultiplayer.class || key == null && action == null;
        if (!"options".equals(title) || next.getClass() != GuiOptions.class) return true;
        if (key != null && key.startsWith(ButtonLayout.EXTRA)) {
            press(next, Instant.optionLayout, key);
            return true;
        }
        if ("options".equals(path) && key == null) return true;
        if ("options.resourcepack".equals(key)) {
            press(next, Instant.optionLayout, "options.resourcepack");
            return true;
        }
        if (path.endsWith("video")) {
            openingVideo = nav;
            try {
                press(next, Instant.optionLayout, "options.video");
            } finally {
                openingVideo = null;
            }
            if (key != null && mc.currentScreen instanceof rip.antimatter.gui.VideoSettings)
                MenuRoutes.open(mc, mc.currentScreen, key);
            return true;
        }
        String option = path.endsWith("sound") ? "options.sounds" : path.endsWith("controls") ? "options.controls"
                : path.endsWith("language") ? "options.language" : path.endsWith("skin") ? "options.skinCustomisation"
                : path.endsWith("chat") ? "options.chat" : null;
        if (option == null || key != null) return false;
        press(next, Instant.optionLayout, option);
        return true;
    }
}
