package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.core.Log;
import rip.antimatter.core.Rivals;
import rip.antimatter.early.AddOnFile;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.fml.loading.FMLPaths;

import java.nio.file.Path;
import java.util.List;

/**
 * Other performance mods are installed ({@link Rivals}): every start says so once, over the title, with the name of each mod and what it does to
 * Antimatter. A start that goes straight into a world says it in the chat.
 */
public final class RivalsNotice {
    /** As many lines as fit above the buttons in a small window with a large GUI. */
    private static final int LINES = 6;
    private static boolean done;

    private RivalsNotice() {
    }

    /** Every client tick until it is said. */
    public static void tick() {
        if (done) return;
        List<Rivals.Rival> found = Rivals.found();
        Minecraft mc = Minecraft.getInstance();
        if (mc.getOverlay() != null) return; // still loading
        if (!looked) {
            looked = true;
            wrong = AddOnFile.wrong(FMLPaths.GAMEDIR.get().resolve("mods"));
            if (wrong != null) Log.warn("Antimatter Shaders does not run: " + wrong + " is not the file for " + (AddOnFile.loader() == null ? "playing without a mod loader" : AddOnFile.loader()));
        }
        Screen now = mc.screen;
        if (wrong != null) {
            wrongFile(mc, now);
            return;
        }
        if (found.isEmpty()) {
            done = true;
            return;
        }
        if (mc.level != null) {
            if (mc.player == null || now != null) return;
            done = true;
            mc.player.sendSystemMessage(Component.translatable(found.size() == 1 ? "antimatter.rivals.chat" : "antimatter.rivals.chatMany", names(found)).withStyle(ChatFormatting.RED));
        } else if (now instanceof TitleScreen || now instanceof SelectWorldScreen || now instanceof JoinMultiplayerScreen) {
            done = true;
            mc.setScreen(new Notice(folder -> {
                if (folder) open();
                else Minecraft.getInstance().setScreen(now);
            }, Component.translatable("antimatter.rivals.title").withStyle(ChatFormatting.RED), text(found), Component.translatable("antimatter.rivals.folder"), Component.translatable("gui.continue")));
        }
    }

    private static boolean looked;
    /** The shader add-on's file when it is the one for another way to play: nothing in the game would say why it is missing. */
    private static String wrong;

    private static void wrongFile(Minecraft mc, Screen now) {
        String loader = AddOnFile.loader();
        Component text = loader == null ? Component.translatable("antimatter.addon.plain", wrong) : Component.translatable("antimatter.addon.loader", wrong, loader);
        if (mc.level != null) {
            if (mc.player == null || now != null) return;
            wrong = null;
            mc.player.sendSystemMessage(Component.translatable("antimatter.addon.title").append(". ").append(text).withStyle(ChatFormatting.RED));
        } else if (now instanceof TitleScreen || now instanceof SelectWorldScreen || now instanceof JoinMultiplayerScreen) {
            wrong = null;
            mc.setScreen(new Notice(folder -> {
                if (folder) open();
                else Minecraft.getInstance().setScreen(now);
            }, Component.translatable("antimatter.addon.title").withStyle(ChatFormatting.RED), text, Component.translatable("antimatter.rivals.folder"), Component.translatable("gui.continue")));
        }
    }

    static Component text(List<Rivals.Rival> found) {
        MutableComponent t = Component.translatable(found.size() == 1 ? "antimatter.rivals.one" : "antimatter.rivals.many").append("\n");
        int shown = found.size() > LINES ? LINES - 1 : found.size();
        for (Rivals.Rival r : found.subList(0, shown)) t.append("\n").append(Component.translatable(r.job().key(), r.name()));
        if (shown < found.size()) t.append("\n").append(Component.translatable("antimatter.rivals.more", names(found.subList(shown, found.size()))));
        return t;
    }

    /** "Sodium, Iris and Lithium". */
    static String names(List<Rivals.Rival> found) {
        List<String> n = found.stream().map(Rivals.Rival::name).toList();
        return n.size() == 1 ? n.get(0) : String.join(", ", n.subList(0, n.size() - 1)) + Say.t(" and ") + n.get(n.size() - 1);
    }

    private static final class Notice extends ConfirmScreen {
        Notice(it.unimi.dsi.fastutil.booleans.BooleanConsumer answer, Component title, Component line, Component yes, Component no) {
            super(answer, title, line, yes, no);
        }

        @Override public void renderBackground(net.minecraft.client.gui.GuiGraphics g) {
            if (minecraft.level == null && !rip.antimatter.core.Config.themeGame)
                rip.antimatter.blur.MenuBlur.title(this, g);
            else super.renderBackground(g);
        }
    }

    private static void open() {
        try {
            Path mods = FMLPaths.GAMEDIR.get().resolve("mods");
            net.minecraft.Util.getPlatform().openFile(mods.toFile());
        } catch (RuntimeException e) {
            Log.warn("The mods folder could not be opened: " + e);
        }
    }
}
