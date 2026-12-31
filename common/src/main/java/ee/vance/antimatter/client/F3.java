package ee.vance.antimatter.client;

import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.cull.EntityCull;
import ee.vance.antimatter.terrain.Terrain;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.List;

/**
 * Antimatter's section of the debug screen; everything else on it is Minecraft's and other mods' own. A title with names and values below it, drawn the
 * way Minecraft 26.4 draws its groups. When it cannot be drawn, the same lines stand there as plain text. Render thread.
 */
public final class F3 {
    private static final int LINE = 9, MARGIN = 3, APART = 5, TITLE = 0x90303030, BODY = 0x90505050, NAME = 0xFFE0E0E0, VALUE = -1;
    private static List<F3Facts.Fact> facts = List.of();
    private static List<String> lines = List.of();
    private static int width;
    private static long since;
    private static boolean broken;

    private F3() {
    }

    /** The section as lines of text, for the right column of the debug screen. */
    static List<String> lines() {
        List<F3Facts.Fact> now = F3Facts.all(Terrain::f3, EntityCull::f3Short);
        if (now != facts) {
            facts = now;
            List<String> l = new ArrayList<>();
            l.add(F3Facts.title(version()));
            for (F3Facts.Fact f : now) l.add(f.name() + ": " + f.value());
            lines = l;
        }
        return lines;
    }

    /** Without the version of Minecraft, which the first line of the screen has already. */
    private static String version() {
        return ModList.get().getModContainerById("antimatter").map(c -> c.getModInfo().getVersion().toString().replaceFirst("^1\\.\\d+(\\.\\d+)?-(?=\\d)", "")).orElse("");
    }

    /** Draws the section in the place its lines have in the right column, and gives the column back without them. */
    public static List<String> section(GuiGraphics g, Font font, List<String> column) {
        if (broken || lines.isEmpty()) return column;
        int at = column.indexOf(lines.get(0)), n = lines.size();
        if (at < 0 || at + n > column.size() || !column.subList(at, at + n).equals(lines)) return column;
        try {
            int names = 0, w = font.width(lines.get(0)) + MARGIN;
            for (F3Facts.Fact f : facts) names = Math.max(names, font.width(f.name() + ":"));
            for (F3Facts.Fact f : facts) w = Math.max(w, names + APART + font.width(f.value()));
            w = hold(w);
            int right = g.guiWidth(), x = right - MARGIN - w, y = 2 + LINE * at;
            g.fill(x - 1, y - 1, x + w + 1, y + LINE - 1, TITLE);
            g.fill(x - 1, y + LINE - 1, x + w + 1, y + LINE * n, BODY);
            g.fill(right - 1, y - 1, right, y + LINE * n, -1);
            g.drawString(font, lines.get(0), x + MARGIN, y, -1, false);
            for (F3Facts.Fact f : facts) {
                y += LINE;
                String name = f.name() + ":";
                g.drawString(font, name, x + names - font.width(name), y, NAME, false);
                g.drawString(font, f.value(), x + names + APART, y, VALUE, false);
            }
            List<String> rest = new ArrayList<>(column);
            for (int i = 0; i < n; i++) rest.set(at + i, "");
            return rest;
        } catch (RuntimeException e) {
            broken = true;
            Log.warn("Antimatter's section of the debug screen is plain text for this session: " + e);
            return column;
        }
    }

    /** Numbers change their width all the time: the section grows at once and gets narrower only after a second. */
    private static int hold(int w) {
        long now = System.nanoTime();
        if (w >= width || now - since > 1_000_000_000L) {
            width = w;
            since = now;
        }
        return width;
    }
}
