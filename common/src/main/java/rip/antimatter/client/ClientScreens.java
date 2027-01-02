package rip.antimatter.client;

import rip.antimatter.early.Say;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/** What lies over the world. */
final class ClientScreens {
    private ClientScreens() {
    }

    /** A player is in a world and nothing is open. */
    static boolean none(Minecraft mc) {
        return mc.player != null && mc.gui.screen() == null && mc.gui.overlay() == null;
    }

    /** A field for several lines of text. */
    static MultiLineEditBox area(Font font, int x, int y, int w, int h, String hint, int most, String words, Consumer<String> changed) {
        var box = MultiLineEditBox.builder().setX(x).setY(y).setPlaceholder(Component.literal(Say.t(hint))).build(font, w, h, Component.literal(Say.t(hint)));
        box.setCharacterLimit(most);
        box.setValue(words);
        box.setValueListener(changed);
        return box;
    }
}
