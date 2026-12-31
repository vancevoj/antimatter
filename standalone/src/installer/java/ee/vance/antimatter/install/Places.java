package ee.vance.antimatter.install;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/** Finds the launchers on this computer. */
final class Places {
    private final boolean windows, mac;
    private final Path home;
    private final Map<String, String> env;
    private final List<Place> out = new ArrayList<Place>();

    private Places(String os, Path home, Map<String, String> env) {
        String o = os.toLowerCase(Locale.ROOT);
        windows = o.contains("win") && !o.contains("darwin");
        mac = o.contains("mac") || o.contains("darwin");
        this.home = home;
        this.env = env;
    }

    static List<Place> find() { return find(System.getProperty("os.name"), Paths.get(System.getProperty("user.home")), System.getenv()); }

    /** The launcher used last comes first, then those that were never opened. The list always holds Mojang's launcher, even when its folder does not exist yet. */
    static List<Place> find(String os, Path home, Map<String, String> env) {
        Places p = new Places(os, home, env);
        p.look();
        Collections.sort(p.out, new Comparator<Place>() { // keeps the order of equals
            @Override public int compare(Place a, Place b) {
                boolean x = a.kind == Place.Kind.NO_WAY, y = b.kind == Place.Kind.NO_WAY;
                return x != y ? (x ? 1 : -1) : Long.compare(b.lastUsed, a.lastUsed);
            }
        });
        return p.out;
    }

    /** What a folder is that the player picked: also right when they picked the one above or below. */
    static Place at(Path folder) {
        if (!Files.isDirectory(folder)) return mojang("Minecraft Launcher", folder);
        for (Path f : new Path[]{folder, folder.resolve("UserData"), folder.resolve("Data"), folder.getParent()}) {
            Place p = f == null ? null : instances(f);
            if (p != null) return p;
        }
        Path below = folder.resolve(".minecraft");
        return mojang("Minecraft Launcher", !looksLikeMinecraft(folder) && looksLikeMinecraft(below) ? below : folder);
    }

    private static boolean looksLikeMinecraft(Path f) {
        return newest(f, "launcher_profiles.json", "launcher_profiles_microsoft_store.json") > 0 || Files.isDirectory(f.resolve("versions"));
    }

    private void look() {
        Path data = windows ? path(env.get("APPDATA"), home.resolve("AppData").resolve("Roaming"))
                : mac ? home.resolve("Library").resolve("Application Support") : path(env.get("XDG_DATA_HOME"), home.resolve(".local").resolve("share"));
        Path flatpak = home.resolve(".var").resolve("app");
        add(mojang("Minecraft Launcher", windows ? data.resolve(".minecraft") : mac ? data.resolve("minecraft") : home.resolve(".minecraft")));
        if (!windows && !mac) {
            // Flatpak and Snap keep a home folder of their own for the launcher. A Snap has one folder per revision; "current" is the one in use.
            for (Path f : new Path[]{flatpak.resolve("com.mojang.Minecraft").resolve(".minecraft"), home.resolve("snap").resolve("mc-installer").resolve("current").resolve(".minecraft")}) {
                if (Files.isDirectory(f)) add(mojang(f.startsWith(flatpak) ? "Minecraft Launcher (Flatpak)" : "Minecraft Launcher (Snap)", f));
            }
        }
        add(instances(data.resolve("PrismLauncher")));
        add(instances(data.resolve("PolyMC")));
        add(instances(data.resolve("multimc")));
        if (windows) {
            Path local = path(env.get("LOCALAPPDATA"), home.resolve("AppData").resolve("Local")), scoop = path(env.get("SCOOP"), home.resolve("scoop")).resolve("persist");
            add(instances(scoop.resolve("prismlauncher")));
            add(instances(scoop.resolve("multimc")));
            // Both can be a folder that was only unpacked somewhere: the usual spots.
            List<Path> spots = new ArrayList<Path>(Arrays.asList(local.resolve("Programs"), home.resolve("Desktop"), home.resolve("Downloads"), home.resolve("Documents"), home));
            if (env.get("OneDrive") != null) spots.add(path(env.get("OneDrive"), home).resolve("Desktop"));
            for (String drive : new String[]{"SystemDrive", "ProgramFiles", "ProgramFiles(x86)"}) if (env.get(drive) != null) spots.add(path(env.get(drive) + "\\", home));
            for (Path s : spots) {
                for (String n : new String[]{"MultiMC", "mmc-stable-win32/MultiMC", "mmc-develop-win32/MultiMC", "PrismLauncher", "PrismLauncher/UserData", "Prism Launcher", "Prism Launcher/UserData"}) add(instances(s.resolve(n)));
            }
        } else if (mac) {
            for (Path apps : new Path[]{Paths.get("/Applications"), home.resolve("Applications")}) add(instances(apps.resolve("MultiMC.app").resolve("Data")));
        } else {
            add(instances(flatpak.resolve("org.prismlauncher.PrismLauncher").resolve("data").resolve("PrismLauncher")));
        }
        Path gd = data.resolve("gdlauncher_carbon").resolve("data");
        if (Files.isDirectory(gd.resolve("instances"))) add(new Place(Place.Kind.NO_WAY, "GDLauncher", gd, newest(gd, "gdl_conf.db"), null, null));
    }

    private void add(Place p) {
        if (p == null) return;
        for (Place o : out) if (same(o.folder, p.folder)) return;
        out.add(p);
    }

    private static boolean same(Path a, Path b) {
        try {
            return a.equals(b) || Files.exists(a) && Files.exists(b) && Files.isSameFile(a, b);
        } catch (IOException e) {
            return false;
        }
    }

    private static Place mojang(String name, Path f) {
        return new Place(Place.Kind.MOJANG, name, f, newest(f, "launcher_profiles.json", "launcher_profiles_microsoft_store.json"), null, null);
    }

    /** Prism Launcher, MultiMC or PolyMC when its settings file is here, otherwise null. */
    private static Place instances(Path f) {
        String[][] known = {{"prismlauncher.cfg", "Prism Launcher"}, {"multimc.cfg", "MultiMC"}, {"polymc.cfg", "PolyMC"}};
        for (String[] k : known) {
            Path cfg = f.resolve(k[0]);
            if (!Files.isRegularFile(cfg)) continue;
            Map<String, String> set = settings(cfg);
            return new Place(Place.Kind.INSTANCES, k[1], f, newest(f, k[0]), inside(f, set.get("InstanceDir"), "instances"), inside(f, set.get("IconsDir"), "icons"));
        }
        return null;
    }

    private static Path inside(Path f, String set, String usual) {
        try {
            return f.resolve(set == null || set.isEmpty() ? usual : set).normalize();
        } catch (InvalidPathException e) {
            return f.resolve(usual);
        }
    }

    /**
     * Name=value lines as Qt writes them: a value may be in quotation marks, a backslash starts an escape
     * (\\, \", \x and hex digits for a letter outside ASCII). MultiMC's older files escape only the backslash.
     */
    static Map<String, String> settings(Path cfg) {
        Map<String, String> out = new HashMap<String, String>();
        try {
            for (String l : new String(Files.readAllBytes(cfg), Charset.forName("UTF-8")).split("\r?\n")) {
                int i = l.indexOf('=');
                if (i > 0) out.put(l.substring(0, i).trim(), unescape(l.substring(i + 1).trim()));
            }
        } catch (IOException unreadable) {
            // the usual folders then
        }
        return out;
    }

    private static String unescape(String v) {
        if (v.length() > 1 && v.startsWith("\"") && v.endsWith("\"")) v = v.substring(1, v.length() - 1);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c != '\\' || i + 1 == v.length()) {
                b.append(c);
                continue;
            }
            c = v.charAt(++i);
            int to = i + 1;
            while (c == 'x' && to < v.length() && to < i + 5 && Character.digit(v.charAt(to), 16) >= 0) to++;
            if (to > i + 1) {
                b.append((char) Integer.parseInt(v.substring(i + 1, to), 16));
                i = to - 1;
            } else b.append(c);
        }
        return b.toString();
    }

    private static Path path(String text, Path otherwise) {
        try {
            return text == null || text.isEmpty() ? otherwise : Paths.get(text);
        } catch (InvalidPathException e) {
            return otherwise;
        }
    }

    private static long newest(Path f, String... names) {
        long t = 0;
        for (String n : names) t = Math.max(t, f.resolve(n).toFile().lastModified());
        return t;
    }
}
