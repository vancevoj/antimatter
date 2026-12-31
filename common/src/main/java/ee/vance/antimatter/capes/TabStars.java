package ee.vance.antimatter.capes;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

import java.util.UUID;

/**
 * The star in front of the names of players with Antimatter in the player list. Off until the player wants it. On a server the game says once in six hours that this player has it, and asks about the others when the
 * list is looked at. All that leaves the computer are scrambled player IDs ({@link CapeProtocol#starKey}): no name, no server, no token. Switched off nothing is sent, and what was said is taken back.
 */
public final class TabStars {
    private static final StarBook BOOK = new StarBook();
    private static Thread job;

    private TabStars() {
    }

    private static UUID me() {
        return Minecraft.getInstance().getUser().getProfileId();
    }

    /** The name as the list is going to show it. Game thread. */
    public static Component name(PlayerInfo player, Component name) {
        return Feature.TAB_STAR.on() && BOOK.star(StarText.id(player), me(), System.nanoTime()) ? StarText.before(name) : name;
    }

    /** Every tick. A world of one's own asks nobody. */
    public static void tick() {
        if (!Feature.TAB_STAR.on() || job != null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.getConnection() == null || mc.getSingleplayerServer() != null) return;
        StarBook.Question q = BOOK.question(me(), System.nanoTime());
        if (q == null) return;
        job = ee.vance.antimatter.plain.Old.background("Antimatter player list stars", () -> {
            int[] stars = null;
            try {
                stars = CapeProtocol.stars(q.me(), q.ask());
            } catch (java.io.IOException | RuntimeException unavailable) {
                // asked again in some minutes
            }
            int[] got = stars;
            mc.execute(() -> {
                job = null;
                if (got == null) BOOK.failed(System.nanoTime());
                else BOOK.answer(q, got, System.nanoTime());
            });
        });
    }

    /** The player has switched it on or off. */
    public static void switched() {
        BOOK.forget();
        UUID me = me();
        if (Feature.TAB_STAR.on() || me.version() != 4) return;
        ee.vance.antimatter.plain.Old.background("Antimatter player list stars", () -> {
            try {
                CapeProtocol.noStar(me);
            } catch (java.io.IOException | RuntimeException unavailable) {
                // the entry goes by itself after thirty days
            }
        });
    }
}
