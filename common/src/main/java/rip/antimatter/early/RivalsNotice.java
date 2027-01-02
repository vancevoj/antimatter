package rip.antimatter.early;

import rip.antimatter.core.Config;
import rip.antimatter.core.Rivals;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.Sys;
import static rip.antimatter.early.VanillaTitle.message;

/** Only use the loader's public id list and filenames of Antimatter Shaders. */
public final class RivalsNotice extends PanelScreen {
    private static boolean done;
    private final String heading, body;
    private final Path mods;

    private RivalsNotice(GuiScreen parent, String heading, String body, Path mods) {
        super(parent);
        this.heading = heading;
        this.body = body;
        this.mods = mods;
    }
    public static GuiScreen before(GuiScreen parent, boolean forge) {
        if (done || Boolean.getBoolean("antimatter.safe")) return parent;
        if (!(parent instanceof GuiMainMenu || parent instanceof net.minecraft.client.gui.GuiMultiplayer
                || parent instanceof net.minecraft.client.gui.GuiWorldSelection)) return parent;
        done = true;
        Path mods = Config.directory().resolveSibling("mods");
        GuiScreen next = parent;
        List<Rivals.Rival> list = Rivals.found();
        if (!list.isEmpty()) {
            StringBuilder text = new StringBuilder(message(list.size() == 1 ? "antimatter.rivals.one" : "antimatter.rivals.many"));
            text.append('\n');
            int lines = Math.min(6, list.size());
            for (int i = 0; i < lines; i++) {
                Rivals.Rival r = list.get(i);
                text.append('\n').append(message(r.job().key(), r.name()));
            }
            if (list.size() > lines) {
                List<String> more = new ArrayList<>();
                for (int i = lines; i < list.size(); i++) more.add(list.get(i).name());
                text.append('\n').append(message("antimatter.rivals.more", String.join(", ", more)));
            }
            next = new RivalsNotice(next, message("antimatter.rivals.title"), text.toString(), mods);
        }
        String file = rip.antimatter.shading.ShaderFile.wrong(mods, Instant.VERSION, forge);
        if (file != null) {
            String text = forge ? message("antimatter.addon.loader", file, "Forge") : message("antimatter.addon.plain", file);
            next = new RivalsNotice(next, message("antimatter.addon.title"), text, mods);
        }
        return next;
    }
    /** Startup can hand off directly into a world, skipping the normal menu. */
    public static void direct(Minecraft mc) {
        if (done || mc.currentScreen != null || mc.player == null || Boolean.getBoolean("antimatter.safe")) return;
        done = true;
        String file = rip.antimatter.shading.ShaderFile.wrong(Config.directory().resolveSibling("mods"), Instant.VERSION, Instant.forge());
        if (file != null) {
            String body = Instant.forge() ? message("antimatter.addon.loader", file, "Forge") : message("antimatter.addon.plain", file);
            chat(mc, message("antimatter.addon.title") + ". " + body);
        }
        List<String> names = new ArrayList<>();
        for (Rivals.Rival r : Rivals.found()) names.add(r.name());
        if (names.size() == 1) chat(mc, message("antimatter.rivals.chat", names.get(0)));
        else if (!names.isEmpty()) {
            String last = names.remove(names.size() - 1);
            chat(mc, message("antimatter.rivals.chatMany", String.join(", ", names) + " and " + last));
        }
    }

    private static void chat(Minecraft mc, String text) {
        mc.ingameGUI.getChatGUI().printChatMessage(new net.minecraft.util.text.TextComponentString("\u00a7c" + text));
    }

    @Override protected boolean settingsTheme() { return false; }
    @Override protected String version() { return null; }

    @Override protected void paint() {
        int cx = width / 2;
        int max = Math.min(440, width - 28);
        List<String> lines = mc.fontRenderer.listFormattedStringToWidth(body, max);
        int y = Math.max(32, (height - lines.size() * 11) / 2 - 18);
        center(heading, cx, y - 22, 0xffff5555);
        for (String line : lines) {
            center(line, cx, y, 0xfff7f9ff);
            y += 11;
        }
        y = Math.min(height - 34, y + 12);
        button("folder", cx - 155, y, 150, message("antimatter.rivals.folder"), () -> Sys.openURL(mods.toUri().toString()));
        button("continue", cx + 5, y, 150, "Continue", this::dismiss);
    }
}
