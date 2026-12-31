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
 * Remembers, per pack, whether the two-phase load ever went wrong. A launch that dies while the second phase
 * is still pending (crash, kill) leaves a marker; the next launch of the same pack then loads in the vanilla
 * order and keeps doing so until the mod set or resource packs change.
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
            P.store(w, "Antimatter two-phase load state. Delete to retry the fast load on this pack.");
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

    /** True when this pack must load in the vanilla order (an earlier two-phase load did not finish). */
    public static synchronized boolean vanillaOrder(String pack) {
        load();
        String pending = P.getProperty("pending");
        if (pending != null && pending.equals(pack)) {
            Log.warn("The last launch ended before the background load finished. Loading in the vanilla order for this pack from now on (delete config/" + FILE + " to retry).");
            P.remove("pending");
            markFailed(pack);
            return true;
        }
        String failed = P.getProperty("failed", "");
        return List.of(failed.split(",")).contains(pack);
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
        if (P.remove("pending") != null) {
            save();
        }
    }
}
