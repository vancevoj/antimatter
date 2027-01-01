package ee.vance.antimatter.boot.cache;

import java.util.Set;
import java.util.Locale;
import net.minecraftforge.fml.loading.LoadingModList;
import net.minecraftforge.fml.loading.moddiscovery.ModFileInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Antimatter's classes first, then menu mods' classes, then everything else ({@code boot.modOrder}): the order
 * used to warm classes. Forge keeps its own dependency order during construction. A class belongs to a mod by its package (each mod jar's packages
 * as FML's module layer sees them).
 */
final class MenuFirst {
    private final Map<String, Integer> rankOfPackage = new HashMap<>();

    private static final Set<String> MENU_IDS = Set.of("fancymenu", "konkrete", "melody", "drippyloadingscreen", "spiffyhud", "bhmenu",
            "custommainmenu", "mainmenucredits", "isxander_main_menu_credits", "seamless_loading_screen", "loadingscreens", "panoramica",
            "fancyloadingscreen", "custom_splash_screen", "fancy_menu");
    private static final String[] MENU_WORDS = {"menu", "loadingscreen", "loading_screen", "titlescreen", "title_screen", "panorama", "splash"};

    static boolean isMenuId(String id) {
        String s = id.toLowerCase(Locale.ROOT);
        if (MENU_IDS.contains(s)) {
            return true;
        }
        for (String w : MENU_WORDS) {
            if (s.contains(w)) {
                return true;
            }
        }
        return false;
    }

    private MenuFirst() {
    }

    static MenuFirst current() {
        MenuFirst m = new MenuFirst();
        try {
            m.add("antimatter", 0);
            for (var mod : LoadingModList.get().getMods()) {
                if (isMenuId(mod.getModId())) m.add(mod.getModId(), 1);
            }
        } catch (Throwable ignored) {
            // no mod list yet: everything keeps its place
        }
        return m;
    }

    private void add(String modId, int rank) {
        ModFileInfo f = LoadingModList.get().getModFileById(modId);
        if (f == null) {
            return;
        }
        for (String p : f.getFile().getSecureJar().moduleDataProvider().descriptor().packages()) {
            rankOfPackage.putIfAbsent(p, rank);
        }
    }

    boolean any() {
        return !rankOfPackage.isEmpty();
    }

    /** 0 Antimatter, 1 menu mods, 2 anything else. */
    int rank(String className) {
        int dot = className.lastIndexOf('.');
        Integer r = dot < 0 ? null : rankOfPackage.get(className.substring(0, dot));
        return r == null ? 2 : r;
    }

    /** Stable reorder by rank. */
    <T> List<T> order(List<T> in, Function<T, String> className) {
        if (!any()) {
            return in;
        }
        List<List<T>> buckets = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (T t : in) {
            buckets.get(rank(className.apply(t))).add(t);
        }
        List<T> out = new ArrayList<>(in.size());
        buckets.forEach(out::addAll);
        return out;
    }
}
