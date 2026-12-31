package ee.vance.antimatter.capes;

import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/** The star as a letter of a font of our own (assets/antimatter/font/star.json), so every player list makes room for it by itself. */
final class StarText {
    private static final Component STAR = Component.literal("\u2726 ").withStyle(Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("antimatter", "star"))).withColor(0xFFFFFF).withItalic(false));

    private StarText() {
    }

    static UUID id(PlayerInfo player) {
        return player.getProfile().id();
    }

    static Component before(Component name) {
        return Component.empty().append(STAR).append(name);
    }
}
