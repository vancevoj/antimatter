package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Log;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;

/**
 * Remembers, per set of mods and resource packs, whether the load in two parts went wrong (see {@link #vanillaOrder}).
 */
public final class BootState {
    private static final String FILE = "antimatter-boot.state";
    private static final Properties P = new Properties();
    private static boolean loaded;

    private BootState() {
    }

    private static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    private static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path p = path();
        if (Files.isRegularFile(p)) {
            try (Reader r = Files.newBufferedReader(p)) {
                P.load(r);
            } catch (IOException | IllegalArgumentException e) {
                Log.warn("Could not read " + p + ": " + e);
            }
        }
    }

    private static synchronized void save() {
        try (Writer w = Files.newBufferedWriter(path())) {
            P.store(w, "Antimatter two-phase load state. Delete to try the fast load again.");
        } catch (IOException e) {
            Log.warn("Could not write " + path() + ": " + e);
        }
    }

    /** Hash of everything that decides what the first load does: mods, versions, selected resource packs. */
    public static String fingerprint(Collection<String> resourcePacks) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            List<String> mods = new ArrayList<>();
            for (var m : ModList.get().getMods()) {
                mods.add(m.getModId() + "@" + m.getVersion());
            }
            mods.sort(null);
            for (String s : mods) {
                md.update(s.getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
            }
            md.update((byte) 1);
            for (String s : resourcePacks) {
                md.update(s.getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
            }
            return HexFormat.of().formatHex(md.digest(), 0, 8);
        } catch (Exception e) {
            return "unknown";
        }
    }

    /**
     * True when this start loads in the game's own order. A start that ended while the second part was still loading (a crash, or somebody
     * ended the program) is followed by one careful start; if the next try ends the same way, the game's order stays until the mods,
     * the resource packs or the versions change.
     */
    public static synchronized boolean vanillaOrder(String pack) {
        load();
        if (List.of(P.getProperty("failed", "").split(",")).contains(pack)) return true;
        String pending = P.getProperty("pending");
        if (pending == null) return false;
        P.remove("pending");
        if (!pending.equals(pack)) {
            P.remove("again");
            save();
            return false;
        }
        if (pack.equals(P.getProperty("again"))) {
            P.remove("again");
            Log.warn("Twice the game ended while its second part was still loading: everything is loaded before the title from now on (delete config/" + FILE + " to try again).");
            markFailed(pack);
        } else {
            P.setProperty("again", pack);
            Log.info("The last start ended before everything was loaded: this one loads everything before the title.");
            save();
        }
        return true;
    }

    public static synchronized void markFailed(String pack) {
        load();
        String failed = P.getProperty("failed", "");
        if (!List.of(failed.split(",")).contains(pack)) {
            P.setProperty("failed", failed.isEmpty() ? pack : failed + "," + pack);
        }
        save();
    }

    public static synchronized void setPending(String pack) {
        load();
        P.setProperty("pending", pack);
        save();
    }

    public static synchronized void clearPending() {
        load();
        P.remove("again");
        if (P.remove("pending") != null) {
            save();
        }
    }
}
