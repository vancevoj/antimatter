package ee.vance.antimatter.early;

import net.neoforged.fml.loading.FMLConfig;
import net.neoforged.neoforgespi.language.IModInfo;
import net.neoforged.neoforgespi.locating.IDependencyLocator;
import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;
import net.neoforged.neoforgespi.locating.IModFile;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Antimatter first, menu mods next ({@code boot.modOrder}): FML's own two levers, set before it sorts the mods.
 *
 * <p>FML 4 sorts mods topologically (declared BEFORE/AFTER orderings plus fml.toml's dependency overrides), breaking
 * ties by discovery order, and every parallel loading step (construction, common and client setup, the rest) starts a
 * mod's task only when the tasks of the mods it was sorted after are done. This runs as the last dependency locator,
 * after every mod file is known and before the sort:
 * <ol>
 * <li>Every mod except Minecraft, NeoForge and the mods Antimatter itself must follow gets an in-memory dependency
 * override "after antimatter" (the same entry a player could write in fml.toml; fml.toml is not touched). So
 * Antimatter is sorted first and its construction and every setup handler finish before any other mod's starts.</li>
 * <li>Every other mod also gets "after" entries for the menu mods (FancyMenu, Konkrete, Drippy, custom main menus and
 * the libraries they require), unless it must precede one of them. FML breaks ties by the hash order of mod ids, so
 * edges are the only way to sort menu mods right after Antimatter; in each parallel step the other mods start once
 * the menu mods' tasks are done.</li>
 * </ol>
 * A mod that declares it loads before Antimatter keeps that (no cycle is ever created). Anything unexpected leaves FML's
 * order exactly as it was.
 */
public final class ModOrder implements IDependencyLocator {
    public static final String KEY = "boot.modOrder";
    static final String SELF = "antimatter";
    private static final Set<String> SYSTEM = Set.of("minecraft", "neoforge");
    /** Menu and loading-screen mods by id, plus any id that names a menu, loading screen, title screen or panorama. */
    private static final Set<String> MENU_IDS = Set.of("fancymenu", "konkrete", "melody", "drippyloadingscreen", "spiffyhud", "bhmenu",
            "custommainmenu", "mainmenucredits", "isxander_main_menu_credits", "seamless_loading_screen", "loadingscreens", "panoramica",
            "fancyloadingscreen", "custom_splash_screen", "fancy_menu");
    private static final String[] MENU_WORDS = {"menu", "loadingscreen", "loading_screen", "titlescreen", "title_screen", "panorama", "splash"};

    private static volatile String status = "";
    private static volatile List<String> menuMods = List.of();

    @Override
    public int getPriority() {
        // After every other dependency locator (jar-in-jar included): all mod files are known.
        return -100_000;
    }

    /** One line for /antimatter boot. */
    public static String status() {
        return "Mod order: " + (status.isEmpty() ? "not run" : status);
    }

    /** Menu mods found at discovery (Antimatter's prefetch and read-ahead put their classes right after its own). */
    public static List<String> menuMods() {
        return menuMods;
    }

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

    @Override
    @SuppressWarnings("unchecked")
    public void scanMods(List<IModFile> loadedMods, IDiscoveryPipeline pipeline) {
        if (!EarlySettings.on(KEY, true)) {
            status = "off by setting";
            return;
        }
        try {
            Map<String, IModInfo> byId = new HashMap<>();
            for (IModFile f : loadedMods) {
                // A library can have an id too (KotlinLangForge), but it is not among the mods FML sorts, and FML warns the player about an entry for something it does not find there.
                if (f.getType() != IModFile.Type.MOD) continue;
                for (IModInfo mi : f.getModInfos()) {
                    byId.put(mi.getModId(), mi);
                }
            }
            if (!byId.containsKey(SELF)) {
                status = "Antimatter's mod file not found among " + byId.size() + " mods";
                Instant.log(status());
                return;
            }
            Map<String, List<FMLConfig.DependencyOverride>> user = FMLConfig.getDependencyOverrides();
            Set<String> mustPrecede = ancestorsOfSelf(byId, user);
            Set<String> menu = menuClosure(byId);
            menuMods = List.copyOf(menu);

            // 1. "after antimatter" for every mod Antimatter may precede; 2. "after each menu mod" for every mod the
            // menu mods may precede. FML breaks ties by the hash order of mod ids (its unique mod list is grouped in a
            // hash map), so only these edges put menu mods right after Antimatter.
            Set<String> menuAncestors = new HashSet<>();
            for (String m : menu) {
                menuAncestors.addAll(ancestorsOf(m, byId, user));
            }
            Map<String, List<FMLConfig.DependencyOverride>> merged = new HashMap<>(user);
            int added = 0, menuEdges = 0;
            for (String id : byId.keySet()) {
                if (id.equals(SELF) || SYSTEM.contains(id) || mustPrecede.contains(id)) {
                    continue;
                }
                List<FMLConfig.DependencyOverride> l = new ArrayList<>(merged.getOrDefault(id, List.of()));
                l.add(new FMLConfig.DependencyOverride(SELF, false));
                added++;
                if (!menu.contains(id) && !menuAncestors.contains(id)) {
                    for (String m : menu) {
                        if (!mustPrecede.contains(m)) {
                            l.add(new FMLConfig.DependencyOverride(m, false));
                            menuEdges++;
                        }
                    }
                }
                merged.put(id, List.copyOf(l));
            }
            MethodHandles.Lookup trusted = EarlySettings.trusted();
            MethodHandle set = MethodHandles.privateLookupIn(FMLConfig.class, trusted)
                    .findStaticSetter(FMLConfig.class, "dependencyOverrides", Map.class);
            set.invoke(Collections.unmodifiableMap(merged));
            String reorder = menuEdges + " menu ordering entries (" + menuAncestors.size() + " mods keep their declared place before menu mods)";
            status = String.format("%d mods load after Antimatter (%d keep their declared place before it); menu mods next: %s; %s",
                    added, mustPrecede.size(), menu, reorder);
            Instant.log(status());
        } catch (Throwable t) {
            status = "left as FML sorts it: " + t;
            Instant.log(status());
        }
    }

    /**
     * Mods that must come before Antimatter: declared orderings (X BEFORE antimatter, antimatter AFTER X), the player's
     * own overrides on Antimatter, and transitively everything before those.
     */
    static Set<String> ancestorsOfSelf(Map<String, IModInfo> byId, Map<String, List<FMLConfig.DependencyOverride>> user) {
        return ancestorsOf(SELF, byId, user);
    }

    /** Mods that must come before {@code mod}: declared orderings and the player's overrides, transitively. */
    static Set<String> ancestorsOf(String mod, Map<String, IModInfo> byId, Map<String, List<FMLConfig.DependencyOverride>> user) {
        Map<String, Set<String>> preds = new HashMap<>();
        for (IModInfo mi : byId.values()) {
            for (IModInfo.ModVersion dep : mi.getDependencies()) {
                String other = dep.getModId();
                if (!byId.containsKey(other) || other.equals(mi.getModId())) {
                    continue;
                }
                switch (dep.getOrdering()) {
                    case BEFORE -> preds.computeIfAbsent(other, k -> new HashSet<>()).add(mi.getModId());
                    case AFTER -> preds.computeIfAbsent(mi.getModId(), k -> new HashSet<>()).add(other);
                    default -> {
                    }
                }
            }
        }
        user.forEach((target, list) -> {
            for (FMLConfig.DependencyOverride o : list) {
                if (!o.remove()) {
                    preds.computeIfAbsent(target, k -> new HashSet<>()).add(o.modId());
                }
            }
        });
        Set<String> out = new HashSet<>();
        ArrayDeque<String> todo = new ArrayDeque<>(preds.getOrDefault(mod, Set.of()));
        while (!todo.isEmpty()) {
            String p = todo.poll();
            if (out.add(p)) {
                todo.addAll(preds.getOrDefault(p, Set.of()));
            }
        }
        return out;
    }

    /** Menu mods by id, plus every mod they require (their libraries), Minecraft, NeoForge and Antimatter left out. */
    static Set<String> menuClosure(Map<String, IModInfo> byId) {
        Set<String> out = new LinkedHashSet<>();
        ArrayDeque<String> todo = new ArrayDeque<>();
        for (String id : byId.keySet()) {
            if (isMenuId(id) && !SYSTEM.contains(id) && !id.equals(SELF)) {
                todo.add(id);
            }
        }
        while (!todo.isEmpty()) {
            String id = todo.poll();
            if (!out.add(id)) {
                continue;
            }
            IModInfo mi = byId.get(id);
            for (IModInfo.ModVersion dep : mi.getDependencies()) {
                String d = dep.getModId();
                if (byId.containsKey(d) && !SYSTEM.contains(d) && !d.equals(SELF) && dep.getType() == IModInfo.DependencyType.REQUIRED) {
                    todo.add(d);
                }
            }
        }
        return out;
    }

    @Override
    public String toString() {
        return "antimatter mod order";
    }
}
