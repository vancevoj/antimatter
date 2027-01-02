package rip.antimatter.client;

import rip.antimatter.early.Old;

import java.util.Set;

/**
 * Gives a picture of the game's interface the dark look: light grey panels become near black, their raised edges one thin light line.
 * What has a colour keeps it. Works on the pixels of whatever resource pack is in use, and leaves pictures alone that are dark already.
 */
public final class Dye {
    /** Brightness before and after, for everything grey. */
    private static final int[][] CURVE = {{0, 108}, {30, 80}, {55, 62}, {85, 42}, {110, 33}, {139, 27}, {170, 19}, {198, 13}, {225, 26}, {255, 74}};
    private static final int[] USUAL = new int[256];

    static {
        for (int k = 1; k < CURVE.length; k++) {
            int[] a = CURVE[k - 1], b = CURVE[k];
            for (int i = a[0]; i <= b[0]; i++) USUAL[i] = a[1] + (b[1] - a[1]) * (i - a[0]) / (b[0] - a[0]);
        }
    }

    private Dye() {
    }

    /** Every sprite that may change, and nothing else: plates, frames, slots, tabs, handles. "_*": with its states and numbers. */
    private static final Set<String> BODIES = Old.set("container/slot", "container/crafter/disabled_slot", "container/horse/chest_slots",
            "container/anvil/text_field", "container/anvil/text_field_*", "container/beacon/button", "container/beacon/button_*", "container/enchanting_table/enchantment_slot", "container/enchanting_table/enchantment_slot_*",
            "container/loom/pattern", "container/loom/pattern_*", "container/stonecutter/recipe", "container/stonecutter/recipe_*",
            "container/loom/scroller", "container/loom/scroller_*", "container/stonecutter/scroller", "container/stonecutter/scroller_*", "container/villager/scroller", "container/villager/scroller_*",
            "container/creative_inventory/scroller", "container/creative_inventory/scroller_*", "container/creative_inventory/tab_*",
            "container/inventory/effect_background", "container/inventory/effect_background_*", "hud/effect_background", "hud/effect_background_*",
            "recipe_book/overlay_recipe", "recipe_book/slot_craftable", "recipe_book/slot_uncraftable", "recipe_book/slot_many_*", "recipe_book/tab", "recipe_book/tab_*",
            "recipe_book/crafting_overlay", "recipe_book/crafting_overlay_*", "recipe_book/furnace_overlay", "recipe_book/furnace_overlay_*",
            "toast/advancement", "toast/recipe", "toast/tutorial", "toast/now_playing", "friends/toast_background", "advancements/tab_*",
            "widget/button", "widget/button_*", "widget/tab", "widget/tab_*", "widget/slider", "widget/slider_*", "widget/scroller", "widget/scroller_*", "widget/text_field", "widget/text_field_*", "widget/slot_frame",
            "popup/background", "social_interactions/background", "friends/background", "friends/background_*", "friends/tab", "friends/tab_*",
            "gamemode_switcher/slot", "gamemode_switcher/selection", "hud/hotbar", "hud/hotbar_selection", "hud/hotbar_offhand_*");
    /** Plates with a symbol painted on them: the plate changes, the symbol stays as it is. */
    private static final Set<String> SIGNED = Old.set("widget/locked_button", "widget/locked_button_*", "widget/unlocked_button", "widget/unlocked_button_*", "widget/cross_button", "widget/cross_button_*",
            "social_interactions/mute_button", "social_interactions/mute_button_*", "social_interactions/unmute_button", "social_interactions/unmute_button_*", "social_interactions/report_button", "social_interactions/report_button_*",
            "recipe_book/button", "recipe_book/button_*", "recipe_book/filter_*", "recipe_book/furnace_filter_*", "toast/system");

    private static boolean in(Set<String> list, String s) {
        if (list.contains(s)) return true;
        for (int i = s.lastIndexOf('_'); i > s.lastIndexOf('/'); i = s.lastIndexOf('_', i - 1)) if (list.contains(s.substring(0, i + 1) + '*')) return true;
        return false;
    }

    /** Whether a sprite may change. Symbols, icons, logos, hearts, bars and arrows never do. */
    public static boolean sprite(String s) {
        return in(BODIES, s) || in(SIGNED, s);
    }

    /** Whether a symbol is painted on this plate. */
    public static boolean signed(String s) {
        return in(SIGNED, s);
    }

    /** Whether a picture that is no sprite shows a panel. Path without "textures/gui/" and ".png". */
    public static boolean picture(String s) {
        return s.startsWith("container/") || s.equals("recipe_book") || s.equals("demo_background") || s.equals("advancements/window");
    }

    private static int light(int c) {
        return ((c >> 16 & 255) * 54 + (c >> 8 & 255) * 183 + (c & 255) * 19) >> 8;
    }

    private static int spread(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
    }

    /** px: ARGB, changed in place. False: nothing to do, the picture stays as it is. */
    public static boolean dye(String name, int[] px, int w, int h) {
        boolean hover = name.endsWith("_highlighted"), chosen = name.contains("selected") && !name.contains("unselected"), off = name.contains("disabled") || name.contains("uncraftable");
        boolean plain = name.contains("stonecutter/recipe") || name.contains("loom/pattern") || name.contains("enchantment_slot") || name.contains("beacon/button") || name.contains("anvil/text_field"); // brown and violet there only say what is chosen
        boolean icon = in(SIGNED, name);
        boolean ground = name.contains("background") && !name.contains("effect") && !name.contains("scroller") && !name.contains("slot_");
        boolean blue = hover || name.equals("toast/system");
        boolean bar = name.startsWith("hud/hotbar"), handle = name.contains("scroller") && !name.endsWith("_background") || name.contains("slider_handle"), tab = name.contains("tab_") || name.endsWith("/tab");
        int n = w * h, solid = 0, bright = 0;
        for (int c : px) {
            if ((c >>> 24) < 9) continue;
            solid++;
            if (light(c) > 92 && (plain || spread(c) <= 40)) bright++;
        }
        if (solid == 0 || !bar && !plain && !blue && !ground && !icon && bright < solid * .1f) return false;
        byte[] kind = new byte[n];
        areas(px, w, h, kind);
        if (icon) plate(px, w, h, kind, blue);
        else if (w >= 64 && h >= 64) signs(px, w, h, kind);
        int[] was = px.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x, c = was[i], a = c >>> 24;
                if (a == 0 || kind[i] == 2) continue;
                float keep = plain || blue && (c & 255) > (c >> 16 & 255) + 14 && (c & 255) > (c >> 8 & 255) ? 0 : Math.min(1, Math.max(0, (spread(c) - 22) / 40f));
                if (keep == 1) continue;
                int l = light(c), v;
                if (bar) v = name.endsWith("selection") ? Math.min(255, l < 40 ? l : 120 + l * 135 / 255) : l < 8 ? 84 : a < 255 || l < 90 ? 8 : 16 + l / 5;
                else if (icon) {
                    v = edge(was, w, h, x, y) ? hover ? 190 : 84 : hover ? 46 : 26;
                    if (off) v = v * 6 / 10;
                }
                else if (kind[i] == 1) v = l < 15 ? 7 : 9 + l / 7;
                else if ((l > 240 || l > 74 && l < 96) && raised(was, w, h, x, y)) v = l > 240 ? 30 : 9;
                else {
                    v = ground && l > 84 && l < 175 ? 12 : USUAL[l];
                    if (handle) v = off ? v : Math.min(255, 40 + v * 2);
                    else if (off) v = v * 6 / 10;
                    else if (hover || chosen) v = l < 20 || !tab && edge(was, w, h, x, y) ? chosen ? 226 : 176 : tab ? v + 6 : v + 24;
                }
                int r = mix(c >> 16 & 255, v, keep), g = mix(c >> 8 & 255, v, keep), b = mix(c & 255, Math.min(255, v + (v < 60 ? 2 : 0)), keep);
                px[i] = a << 24 | r << 16 | g << 8 | b;
            }
        }
        return true;
    }

    /** Whether a picture as a whole is light: words on it have to be dark. */
    public static boolean light(int[] px) {
        long sum = 0;
        int n = 0;
        for (int c : px) {
            if ((c >>> 24) < 128) continue;
            sum += light(c);
            n++;
        }
        return n > 0 && sum / n > 96;
    }

    private static int mix(int was, int now, float keep) {
        return Math.round(was * keep + now * (1 - keep));
    }

    /** Dark and even in places at least three wide is a window onto something or a list, and stays dark; a thinner one is a line. */
    private static void areas(int[] px, int w, int h, byte[] kind) {
        for (int y = 1; y < h - 1; y++) {
            next:
            for (int x = 1; x < w - 1; x++) {
                int l = light(px[y * w + x]);
                if (l > 92) continue;
                for (int d = 0; d < 9; d++) {
                    int c = px[(y - 1 + d / 3) * w + x - 1 + d % 3];
                    if ((c >>> 24) < 9 || Math.abs(light(c) - l) > 9) continue next;
                }
                for (int d = 0; d < 9; d++) kind[(y - 1 + d / 3) * w + x - 1 + d % 3] = 1;
            }
        }
    }

    /** What lies bare on a panel and is no slot, list or frame is a symbol: arrows, plus signs, flames, pipes, the hammer. They keep their colours. */
    private static void signs(int[] px, int w, int h, byte[] kind) {
        int[] place = new int[w * h];
        boolean[] seen = new boolean[w * h];
        painted(px, w, h, kind, place, seen);
        int edge = Math.max(8, Math.min(w, h) * 14 / 256);
        for (int pass = 0; pass < 2; pass++) { // first the grey of slots alone (pipes touch the slots they lead to), then whole things
            java.util.Arrays.fill(seen, false);
            for (int s = 0; s < px.length; s++) {
                if (seen[s] || !part(px[s], pass) || kind[s] == 2) continue;
                int n = 1, bare = 0, framed = 0;
                int x0 = w, x1 = 0, y0 = h, y1 = 0;
                boolean straight = false;
                place[0] = s;
                seen[s] = true;
                for (int k = 0; k < n; k++) {
                    int x = place[k] % w, y = place[k] / w;
                    if (pass == 1 && !straight) straight = straight(px, w, h, x, y, edge);
                    x0 = Math.min(x0, x);
                    x1 = Math.max(x1, x);
                    y0 = Math.min(y0, y);
                    y1 = Math.max(y1, y);
                    for (int d = 0; d < (pass == 0 ? 4 : 8); d++) {
                        int u = x + DX[d], v = y + DY[d];
                        if (u < 0 || v < 0 || u >= w || v >= h) continue;
                        int j = v * w + u, c = px[j];
                        if (part(c, pass)) {
                            if (!seen[j]) {
                                seen[j] = true;
                                place[n++] = j;
                            }
                        } else if ((c >>> 24) > 8) {
                            int l = light(c);
                            if (l > 180 && l < 215) bare++;
                            else framed++;
                            if (pass == 0 && l > 92 && l <= 116 && spread(c) <= 22) kind[j] = 2; // a shape in a slot that shows what belongs into it
                        }
                    }
                }
                if (pass == 0 ? bare > framed : !straight || Math.min(x1 - x0, y1 - y0) < edge * 11 / 14) for (int k = 0; k < n; k++) kind[place[k]] = 2;
            }
        }
    }

    /** Small things in colour, with the grey around them that belongs to them: the pyramids of the beacon, the wood of the hammer. */
    private static void painted(int[] px, int w, int h, byte[] kind, int[] place, boolean[] seen) {
        int scale = Math.max(1, Math.min(w, h) / 256), most = 600 * scale * scale, edge = 8 * scale;
        for (int s = 0; s < px.length; s++) {
            if (seen[s] || (px[s] >>> 24) < 9 || spread(px[s]) <= 40) continue;
            int n = 1;
            place[0] = s;
            seen[s] = true;
            for (int k = 0; k < n; k++) n = around(px, w, h, place, seen, k, n, kind, true, edge);
            if (n > most) continue;
            int from = 0;
            for (int step = 0; step < 6 * scale; step++) {
                int to = n;
                for (int k = from; k < to; k++) n = around(px, w, h, place, seen, k, n, kind, false, edge);
                from = to;
            }
            for (int k = 0; k < n; k++) kind[place[k]] = 2;
        }
    }

    private static int around(int[] px, int w, int h, int[] place, boolean[] seen, int k, int n, byte[] kind, boolean colour, int edge) {
        int x = place[k] % w, y = place[k] / w;
        for (int d = 0; d < 8; d++) {
            int x1 = x + DX[d], y1 = y + DY[d], j = y1 * w + x1;
            if (x1 < 0 || y1 < 0 || x1 >= w || y1 >= h || seen[j] || (px[j] >>> 24) < 9) continue;
            if (colour ? spread(px[j]) <= 40 : kind[j] == 1 || line(px, w, h, x1, y1, edge)) continue;
            seen[j] = true;
            place[n++] = j;
        }
        return n;
    }

    /** Part of a straight line of one colour, across or down. */
    private static boolean line(int[] px, int w, int h, int x, int y, int n) {
        int c = px[y * w + x], a = x, b = x;
        while (a > 0 && px[y * w + a - 1] == c && b - a < n) a--;
        while (b < w - 1 && px[y * w + b + 1] == c && b - a < n) b++;
        if (b - a + 1 >= n) return true;
        a = b = y;
        while (a > 0 && px[(a - 1) * w + x] == c && b - a < n) a--;
        while (b < h - 1 && px[(b + 1) * w + x] == c && b - a < n) b++;
        return b - a + 1 >= n;
    }

    private static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1}, DY = {0, 0, 1, -1, 1, -1, 1, -1};

    private static boolean part(int c, int pass) {
        if (pass == 0) return middle(c);
        if ((c >>> 24) < 9) return false;
        int l = light(c);
        return l <= 180 || l >= 215 || spread(c) > 22;
    }

    /** On a dark or white line of one colour: the edge of a slot or a frame. */
    private static boolean straight(int[] px, int w, int h, int x, int y, int n) {
        int c = px[y * w + x], l = light(c);
        return (l <= 66 || l >= 236) && spread(c) <= 22 && line(px, w, h, x, y, n);
    }

    /** Finds the plate below a symbol: from its edge inwards as far as its own colour goes. All that is left is the symbol. */
    private static void plate(int[] px, int w, int h, byte[] kind, boolean blue) {
        int m = Math.max(2, Math.min(w, h) / 10), n = 0, count = 0, from = (h / 2) * w; // the colour in the middle of the left side, inside of the edge
        int[] some = new int[h];
        for (int y = m; y < h - m; y++) some[count++] = light(px[y * w + m]);
        java.util.Arrays.sort(some, 0, count);
        int base = count == 0 ? light(px[from]) : some[count / 2];
        int[] place = new int[w * h];
        java.util.Arrays.fill(kind, (byte) 2);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (x >= m && y >= m && x < w - m && y < h - m) continue;
                kind[y * w + x] = 0;
                place[n++] = y * w + x;
            }
        }
        for (int k = 0; k < n; k++) {
            int x = place[k] % w, y = place[k] / w;
            for (int d = 0; d < 4; d++) {
                int x1 = x + DX[d], y1 = y + DY[d];
                if (x1 < 0 || y1 < 0 || x1 >= w || y1 >= h) continue;
                int j = y1 * w + x1, c = px[j];
                if (kind[j] != 2 || (c >>> 24) < 9 || Math.abs(light(c) - base) > 20 || spread(c) > 22 && !(blue && (c & 255) > (c >> 16 & 255) + 14 && (c & 255) > (c >> 8 & 255))) continue;
                kind[j] = 0;
                place[n++] = j;
            }
        }
    }

    private static boolean middle(int c) {
        int l = light(c);
        return (c >>> 24) > 8 && l > 116 && l < 162 && spread(c) <= 22;
    }

    /** White beside the outline of a panel: its raised edge, which the outline already shows. */
    private static boolean raised(int[] px, int w, int h, int x, int y) {
        for (int d = 0; d < 25; d++) {
            int x1 = x - 2 + d % 5, y1 = y - 2 + d / 5;
            if (x1 < 0 || y1 < 0 || x1 >= w || y1 >= h) return true;
            int c = px[y1 * w + x1];
            if ((c >>> 24) < 9 || light(c) < 12) return true;
        }
        return false;
    }

    private static boolean edge(int[] px, int w, int h, int x, int y) {
        return x == 0 || y == 0 || x == w - 1 || y == h - 1 || (px[y * w + x - 1] >>> 24) < 9 || (px[y * w + x + 1] >>> 24) < 9 || (px[(y - 1) * w + x] >>> 24) < 9 || (px[(y + 1) * w + x] >>> 24) < 9;
    }
}
