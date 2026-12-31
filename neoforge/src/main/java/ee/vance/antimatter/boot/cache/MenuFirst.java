package ee.vance.antimatter.boot.cache;

import ee.vance.antimatter.early.ModOrder;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Antimatter's classes first, then menu mods' classes, then everything else ({@code boot.modOrder}): the order
 * the class prefetch and Mixin's read-ahead work in. A class belongs to a mod by its package (each mod jar's packages
 * as FML's module layer sees them).
 */
final class MenuFirst {
    private final Map<String, Integer> rankOfPackage = new HashMap<>();

    private MenuFirst() {
    }

    static MenuFirst current() {
        MenuFirst m = new MenuFirst();
        try {
            m.add("antimatter", 0);
            for (String id : ModOrder.menuMods()) {
                m.add(id, 1);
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
