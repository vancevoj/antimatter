package ee.vance.antimatter.start;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

/**
 * What one start tells the next: whether it got through, and the small texts the finished title showed. After a start whose
 * early window failed, or that never reached the title, the next one goes without it; after two such starts in a row it stays
 * off (switching it off in the settings forgets the count). Both are said in the game's log.
 */
final class StartMemory {
    private static final int LIMIT = 2;
    private final Path file;
    private final Properties p = new Properties();

    StartMemory(Path config) {
        file = config.resolve("antimatter-start.properties");
        try (Reader r = Files.newBufferedReader(file)) {
            p.load(r);
        } catch (IOException | IllegalArgumentException none) {
            // the first start
        }
    }

    private int fails() {
        try {
            return Integer.parseInt(p.getProperty("fails", "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Whether this start may show the early window. what: version of the game, of Antimatter: a change starts over. */
    boolean begin(String what) {
        if (!what.equals(p.getProperty("version"))) {
            String settings = p.getProperty("settings");
            p.clear();
            p.setProperty("version", what);
            if (settings != null) p.setProperty("settings", settings);
        }
        boolean broke = "true".equals(p.getProperty("running")), skip = "true".equals(p.getProperty("skip"));
        int fails = fails();
        if (broke) p.setProperty("fails", String.valueOf(++fails));
        if (fails >= LIMIT) {
            if (broke) save("false");
            StartLog.log("the early window is off, it failed in " + fails + " starts in a row (to try it again: switch it off and on in Antimatter's settings)");
            return false;
        }
        if (broke || skip) {
            save("false");
            StartLog.log(broke ? "the last start with the early window did not get to the title, this one goes without it" : "the early window failed in the last start, this one goes without it");
            return false;
        }
        p.setProperty("running", "true");
        save();
        return true;
    }

    void done(boolean well) {
        p.setProperty("fails", well ? "0" : String.valueOf(fails() + 1));
        save(String.valueOf(!well));
    }

    /** No start is running any more. skip: whether the next one goes without the early window. */
    private void save(String skip) {
        p.setProperty("running", "false");
        p.setProperty("skip", skip);
        save();
    }

    static void forget(Path config) {
        try {
            Files.deleteIfExists(config.resolve("antimatter-start.properties"));
        } catch (IOException ignored) {
            // it is only read when the early window is on
        }
    }

    List<String> lines(String name, List<String> none) {
        String s = p.getProperty(name);
        return s == null ? none : s.isEmpty() ? List.of() : List.of(s.split("\n"));
    }

    String get(String key) {
        return p.getProperty(key);
    }

    void set(String key, String value) {
        p.setProperty(key, value);
    }

    void save() {
        try {
            Files.createDirectories(file.getParent());
            Path t = file.resolveSibling(file.getFileName() + ".new");
            try (Writer w = Files.newBufferedWriter(t)) {
                p.store(w, "Antimatter: how the last start went");
            }
            Files.move(t, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            StartLog.log("not saved: " + e);
        }
    }
}
