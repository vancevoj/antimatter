package rip.antimatter.capes;

import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;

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
        return Minecraft.getMinecraft().getSession().getProfile().getId();
    }

    public static String format(net.minecraft.scoreboard.Team team, String player) {
        return name(player, net.minecraft.scoreboard.ScorePlayerTeam.formatPlayerName(team, player));
    }

    /** The name as the list is going to show it. Game thread. */
    public static String name(String playerName, String name) {
        if (!Feature.TAB_STAR.on() || Minecraft.getMinecraft().theWorld == null) return name;
        // This protocol sends names alone. Only a tracked player has a reliable UUID.
        EntityPlayer player = Minecraft.getMinecraft().theWorld.getPlayerEntityByName(playerName);
        if (player == null || name == null) return name;
        UUID id = player.getUniqueID(), self = me();
        return id != null && self != null && BOOK.star(id, self, System.nanoTime()) ? "\u00a7f\u2726 \u00a7r" + name : name;
    }

    /** Every tick. A world of one's own asks nobody. */
    public static void tick() {
        if (!Feature.TAB_STAR.on() || job != null) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.getNetHandler() == null || mc.getIntegratedServer() != null) return;
        if (me() == null) return;
        StarBook.Question q = BOOK.question(me(), System.nanoTime());
        if (q == null) return;
        job = rip.antimatter.early.Old.background("Antimatter player list stars", () -> {
            int[] stars = null;
            try {
                stars = CapeProtocol.stars(q.me(), q.ask());
            } catch (java.io.IOException | RuntimeException unavailable) {
                // asked again in some minutes
            }
            int[] got = stars;
            mc.addScheduledTask(() -> {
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
        if (Feature.TAB_STAR.on() || me == null || me.version() != 4) return;
        rip.antimatter.early.Old.background("Antimatter player list stars", () -> {
            try {
                CapeProtocol.noStar(me);
            } catch (java.io.IOException | RuntimeException unavailable) {
                // the entry goes by itself after thirty days
            }
        });
    }
}
