package rip.antimatter.early;

import java.util.*;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.DisplayMode;

/** Fullscreen modes advertised by this display. The first entry restores Minecraft's normal choice. */
public final class Monitor {
    private static volatile List<DisplayMode> modes;
    private Monitor() {}

    private static List<DisplayMode> modes() {
        if (modes == null) {
            List<DisplayMode> list = new ArrayList<>();
            try {
                int depth = Display.getDesktopDisplayMode().getBitsPerPixel();
                for (DisplayMode mode : Display.getAvailableDisplayModes()) {
                    if (mode.isFullscreenCapable() && mode.getBitsPerPixel() >= depth && !list.contains(mode)) list.add(mode);
                }
                list.sort(Comparator.comparingInt(DisplayMode::getWidth).thenComparingInt(DisplayMode::getHeight)
                        .thenComparingInt(DisplayMode::getFrequency).thenComparingInt(DisplayMode::getBitsPerPixel));
            } catch (Exception | LinkageError unavailable) { list.clear(); }
            modes = list;
        }
        return modes;
    }

    static int size() { return modes().size(); }

    static double at(NavOptions opts) {
        DisplayMode current = choose(opts.get("resolution", ""), null);
        return current == null ? 0 : (modes().indexOf(current) + 1.0) / size();
    }

    private static String key(DisplayMode m) {
        return m.getWidth() + "x" + m.getHeight() + "@" + m.getFrequency() + ":" + m.getBitsPerPixel();
    }

    static String label(NavOptions opts, VanillaTitle title) {
        DisplayMode selected = choose(opts.get("resolution", ""), null);
        if (selected == null) return title.tr("options.fullscreen.current");
        return selected.getWidth() + "x" + selected.getHeight() + " @ " + selected.getFrequency() + " Hz";
    }

    static void select(NavOptions opts, double value) {
        int index = (int) Math.round(value * size()) - 1;
        opts.set("resolution", index < 0 ? "" : key(modes().get(index)));
    }

    public static DisplayMode choose(String wanted, DisplayMode fallback) {
        if (!wanted.isEmpty()) for (DisplayMode mode : modes()) if (wanted.equals(key(mode))) return mode;
        return fallback;
    }
}
