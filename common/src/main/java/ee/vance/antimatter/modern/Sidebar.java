package ee.vance.antimatter.modern;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.NumberFormat;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The scoreboard at the right edge ({@code text.layout}), up on most servers all the time. The game collects all scores,
 * sorts them, builds names and numbers and measures them in every frame. Here that happens when a score, a team or the
 * objective changed; what is drawn is the same. Render thread.
 */
public final class Sidebar {
    private static final Comparator<PlayerScoreEntry> ORDER = Comparator.comparing(PlayerScoreEntry::value).reversed().thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER);

    private record Row(Component name, Component score, int scoreWidth) {
    }

    private record Board(Component title, int titleWidth, int width, List<Row> rows) {
    }

    private static Scoreboard of;
    private static Objective shown;
    private static int version, fonts;
    private static Board board;
    private static long drawn, built, checked;

    private Sidebar() {
    }

    private static Board build(Font font, Objective objective) {
        Scoreboard s = objective.getScoreboard();
        NumberFormat format = objective.numberFormatOrDefault(StyledFormat.SIDEBAR_DEFAULT);
        Component title = objective.getDisplayName();
        int titleWidth = font.width(title), width = titleWidth, spacer = font.width(": ");
        List<Row> rows = new ArrayList<>();
        for (PlayerScoreEntry e : s.listPlayerScores(objective).stream().filter(e -> !e.isHidden()).sorted(ORDER).limit(15L).toList()) {
            PlayerTeam team = s.getPlayersTeam(e.owner());
            Component name = PlayerTeam.formatNameForTeam(team, e.ownerName()), score = e.formatValue(format);
            int w = font.width(score);
            rows.add(new Row(name, score, w));
            width = Math.max(width, font.width(name) + (w > 0 ? spacer + w : 0));
        }
        return new Board(title, titleWidth, width, rows);
    }

    /** {@code Hud.displayScoreboardSidebar}. False: the game does it. */
    public static boolean draw(GuiGraphicsExtractor g, Font font, Objective objective) {
        if (!Feature.TEXT_LAYOUT.on()) return false;
        Scoreboard s = objective.getScoreboard();
        if (board == null || s != of || objective != shown || s.antimatter$version != version || GuiText.epoch() != fonts) {
            of = s;
            shown = objective;
            version = s.antimatter$version;
            fonts = GuiText.epoch();
            board = build(font, objective);
            built++;
        } else if ((drawn & 1023) == 0) {   // a change nobody told us about would show here
            checked++;
            if (!build(font, objective).equals(board)) {
                Guard.disable(Feature.TEXT_LAYOUT, "the scoreboard changed without a word");
                return false;
            }
        }
        drawn++;
        Board b = board;
        int rows = b.rows.size(), bottom = g.guiHeight() / 2 + rows * 9 / 3, left = g.guiWidth() - b.width - 3, right = g.guiWidth() - 3 + 2;
        var options = Minecraft.getInstance().options;
        int top = bottom - rows * 9;
        int back = options.getBackgroundColor(0.3F), head = options.getBackgroundColor(0.4F);
        g.fill(left - 2, top - 9 - 1, right, top - 1, head);
        g.fill(left - 2, top - 1, right, bottom, back);
        g.text(font, b.title, left + b.width / 2 - b.titleWidth / 2, top - 9, -1, false);
        for (int i = 0; i < rows; i++) {
            Row r = b.rows.get(i);
            int y = bottom - (rows - i) * 9;
            g.text(font, r.name, left, y, -1, false);
            g.text(font, r.score, right - r.scoreWidth, y, -1, false);
        }
        return true;
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Scoreboard: %d frames, put together %d times, %d compared", drawn, built, checked);
    }
}
