package ee.vance.antimatter.boot;

import ee.vance.antimatter.client.VideoList;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.Instant;
import ee.vance.antimatter.early.Scene;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.fml.loading.FMLPaths;

import java.lang.reflect.Field;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * What the real Options and Video Settings screens hold, for the early menus of the next launches: every widget of the
 * Options screen with its place (anchored like the title extras, so any window size works) and every row of Video
 * Settings in order, each widget with its kind, width, text and the option or text key it stands for. The Antimatter
 * button and other mods' rows then show in the early screens from their first frame. An unfamiliar widget is drawn as
 * it looked on the real screen and its click runs on the real one at the hand-over. Both screens are built offscreen
 * (their init and every mod's Init listeners, as when the player opens them), never shown. Written to {@code .antimatter/instant/screens.txt}.
 */
final class ScreenExtras {
    private ScreenExtras() {
    }

    static String capture(Minecraft mc, Screen title) throws Exception {
        int w = title.width, h = title.height;
        List<String> out = new ArrayList<>();
        out.add(Instant.SCREENS_HEADER);
        out.add("lang\t" + mc.options.languageCode);
        out.add("gui\t" + w + "\t" + h);
        out.add("mods\t" + String.join("\t", modJars()));
        OptionsScreen os = new OptionsScreen(title, mc.options);
        // Laid out at its own size, then (the same widgets, Screen.repositionElements) at sizes around it: each widget's
        // places tell how it hangs from the screen (see fit). Its own size last, so its widgets are as the player sees them.
        // Heights {small, small + 60, +200, +400, own}, the small ones low enough to see a cap (150 GUI units high at
        // most); widths {own, own, +200, +400, own} (a narrower screen than the contents would clamp them, no line).
        int lo = Math.min(-120, 150 - h);
        int[] dh = h + lo > 20 ? new int[]{lo, lo + 60, 200, 400, 0} : new int[]{200, 400, 0};
        int[] dw = dh.length == 5 ? new int[]{0, 0, 200, 400, 0} : new int[]{200, 400, 0};
        int[] ds = dh;
        List<int[][]> at = new ArrayList<>(); // per widget, per size: {x, y, w, h} (null where it was not there)
        List<String> keys = new ArrayList<>();
        List<AbstractWidget> first = null, now = List.of();
        for (int k = 0; k < ds.length; k++) {
            os.init(mc, w + dw[k], h + dh[k]);
            now = widgets(os);
            if (first == null) {
                first = now;
                for (AbstractWidget a : now) {
                    at.add(new int[ds.length][]);
                    keys.add(key(a, null));
                }
            }
            for (int i = 0; i < first.size(); i++) {
                // the same widget moved (OptionsScreen), or one built again in its place (a screen that rebuilds)
                AbstractWidget b = i < now.size() ? now.get(i) : null;
                boolean same = b != null && (b == first.get(i) || b.getClass() == first.get(i).getClass() && key(b, null).equals(keys.get(i)));
                at.get(i)[k] = same ? new int[]{b.getX(), b.getY(), b.getWidth(), b.getHeight()} : null;
            }
        }
        int anchored = 0;
        for (int i = 0; i < first.size(); i++) {
            AbstractWidget a = i < now.size() ? now.get(i) : first.get(i);
            int[][] pos = at.get(i);
            int[] p = pos[ds.length - 1];
            if (p == null) {
                continue;
            }
            int[] fx = fit(pos, dw, 0, w), fy = fit(pos, dh, 1, h);
            boolean ok = fx != null && fy != null;
            if (ok) {
                anchored++;
            }
            out.add(String.join("\t", "options", Integer.toString(i), Integer.toString(p[0]), Integer.toString(p[1]),
                    Integer.toString(p[2]), Integer.toString(p[3]),
                    ok ? fx[0] + "," + fx[1] + "," + cap(fx[2]) : "-", ok ? fy[0] + "," + fy[1] + "," + cap(fy[2]) : "-",
                    kind(a), Boolean.toString(a.active), value(a), clean(keys.get(i)), clean(a.getMessage().getString())));
        }
        VideoSettingsScreen vs = new VideoSettingsScreen(os, mc, mc.options);
        vs.init(mc, w, h);
        int rows = 0;
        OptionsList list = (OptionsList) field(OptionsSubScreen.class, "list").get(vs);
        if (list != null) {
            for (GuiEventListener e : list instanceof VideoList video ? video.allRows() : list.children()) {
                if (!(e instanceof net.minecraft.client.gui.components.events.ContainerEventHandler row)) {
                    continue;
                }
                Map<AbstractWidget, OptionInstance<?>> byWidget = options(row);
                int col = 0;
                for (GuiEventListener c : row.children()) {
                    if (c instanceof AbstractWidget a) {
                        out.add(String.join("\t", "video", Integer.toString(rows), Integer.toString(col++), Integer.toString(a.getWidth()),
                                kind(a), Boolean.toString(a.active), value(a), clean(key(a, byWidget.get(a))), clean(a.getMessage().getString())));
                    }
                }
                rows++;
            }
        }
        Path file = Instant.dir().resolve("screens.txt");
        String text = String.join("\n", out) + "\n";
        if (Files.isRegularFile(file) && Files.readString(file).equals(text)) {
            return null;
        }
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
        return String.format(Locale.ROOT, "early Options screens recorded: Options %d widgets (%d placed for any window size), Video Settings %d rows",
                first.size(), anchored, rows);
    }

    private static final int NONE = Integer.MIN_VALUE;

    private static String cap(int c) {
        return c == NONE ? "-" : Integer.toString(c);
    }

    /**
     * How one coordinate of a widget follows the screen size, from its places at sizes {@code base + ds[k]}: either
     * {@code quarter(size, a) + b} (hangs from 0, a quarter, the middle, three quarters or the end), or that capped from
     * above, {@code min(cap, quarter(size, a) + b)} (HeaderAndFooterLayout: the contents sit 30 under the header while
     * there is room, else move up with the footer). Null when neither fits every place within a pixel (no anchor:
     * shown only at the recorded size). Returns {a, b, cap or NONE}.
     */
    static int[] fit(int[][] pos, int[] ds, int axis, int base) {
        int n = ds.length;
        int v0 = pos[n - 1][axis];
        for (int k = 0; k < n; k++) {
            if (pos[k] == null) {
                return null;
            }
        }
        // ds: {small, small + 60, +200, +400, own} or {+200, +400, own}
        int iHi = n - 3, iHi2 = n - 2, iLo = n == 5 ? 1 : -1, iLo2 = n == 5 ? 0 : -1;
        // a plain anchor
        int dv = pos[iHi][axis] - v0;
        if (dv % 50 == 0 && dv >= 0 && dv <= 200) {
            int a = dv / 50;
            int[] r = {a, v0 - Scene.quarter(base, a), NONE};
            if (fits(r, pos, ds, axis, base)) {
                return r;
            }
        }
        // capped from above: flat at the big sizes, a slope at the small ones
        if (iLo >= 0 && iLo2 >= 0 && pos[iHi][axis] == pos[iHi2][axis]) {
            int cap = pos[iHi2][axis];
            int a = Math.round((pos[iLo][axis] - pos[iLo2][axis]) / 15f);
            if (a >= 0 && a <= 4) {
                int[] r = {a, pos[iLo2][axis] - Scene.quarter(base + ds[iLo2], a), cap};
                if (fits(r, pos, ds, axis, base)) {
                    return r;
                }
            }
        }
        return null;
    }

    private static boolean fits(int[] r, int[][] pos, int[] ds, int axis, int base) {
        for (int k = 0; k < ds.length; k++) {
            int v = Scene.quarter(base + ds[k], r[0]) + r[1];
            if (r[2] != NONE) {
                v = Math.min(r[2], v);
            }
            if (Math.abs(v - pos[k][axis]) > 1) {
                return false;
            }
        }
        return true;
    }

    private static List<AbstractWidget> widgets(Screen s) {
        List<AbstractWidget> l = new ArrayList<>();
        for (GuiEventListener e : s.children()) {
            if (e instanceof AbstractWidget a && a.visible) {
                l.add(a);
            }
        }
        return l;
    }

    /** The widgets of an OptionsList row and the options they show (OptionEntry keeps that map). */
    @SuppressWarnings("unchecked")
    static Map<AbstractWidget, OptionInstance<?>> options(Object row) {
        Map<AbstractWidget, OptionInstance<?>> m = new IdentityHashMap<>();
        for (Class<?> c = row.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Map.class.isAssignableFrom(f.getType())) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(row);
                        if (v instanceof Map<?, ?> map) {
                            map.forEach((k, w) -> {
                                if (k instanceof OptionInstance<?> o && w instanceof AbstractWidget a) {
                                    m.put(a, o);
                                }
                            });
                        }
                    } catch (Throwable ignored) {
                        // not this field
                    }
                }
            }
        }
        return m;
    }

    /**
     * What a widget stands for: "option:CAPTION" for an option's widget (its caption key), else its text key, else its
     * text. The early side maps the keys it knows to its own working widgets; the hand-over finds the real one by it.
     */
    static String key(AbstractWidget a, OptionInstance<?> o) {
        Component cap = o != null ? o.caption : null;
        if (cap == null && a.getMessage().getContents() instanceof TranslatableContents tc && tc.getArgs().length > 0
                && tc.getArgs()[0] instanceof Component c0 && c0.getContents() instanceof TranslatableContents && tc.getKey().startsWith("options.")) {
            cap = c0; // "options.generic_value" and kin: caption, value
        }
        if (cap != null && cap.getContents() instanceof TranslatableContents ct) {
            return "option:" + ct.getKey();
        }
        if (a.getMessage().getContents() instanceof TranslatableContents tc) {
            return tc.getKey();
        }
        return a.getMessage().getString();
    }

    private static String kind(AbstractWidget a) {
        return a instanceof AbstractSliderButton ? "slider" : a instanceof net.minecraft.client.gui.components.AbstractStringWidget ? "label" : "button";
    }

    private static String value(AbstractWidget a) {
        if (a instanceof AbstractSliderButton s) {
            try {
                return String.format(Locale.ROOT, "%.4f", (Double) field(AbstractSliderButton.class, "value").get(s));
            } catch (Throwable ignored) {
                // no handle position
            }
        }
        return "";
    }

    private static String clean(String s) {
        return s.replace('\t', ' ').replace('\n', ' ');
    }

    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    /** The mods folder's jars by name up to their version, Antimatter's own left out: the early side drops the record when they differ. */
    private static TreeSet<String> modJars() {
        TreeSet<String> s = new TreeSet<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(FMLPaths.MODSDIR.get(), "*.jar")) {
            for (Path p : ds) {
                String stem = Instant.modStem(p.getFileName().toString());
                if (!stem.toLowerCase(Locale.ROOT).equals("antimatter")) {
                    s.add(stem); // add-ons ("antimatter-shaders") count: they add rows
                }
            }
        } catch (Exception e) {
            Log.info("Instant home: mods folder not listed for the early Options screens: " + e);
        }
        return s;
    }
}
