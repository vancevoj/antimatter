package rip.antimatter.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * config/antimatter.properties, readable before any class of the game loads. The file holds only what the player changed;
 * defaults are written as comments, so better defaults in an update reach everyone who did not touch them.
 */
public final class Config {
    public static final String FILE = "antimatter.properties";
    /** Values that are not switches: key, normal value, least, most, what it does. */
    private static final Object[][] NUMBERS = {
            {"mesher.verify", 64, 0, 4096, "One section of land in this many is also built by the game's own code and compared (0: never)."},
            {"mesher.verifyFirst", 64, 0, 4096, "This many sections at the start are all compared."},
            {"chunks.uploadKB", 4096, 256, 65536, "Largest amount of new land that goes to the graphics card in one frame, in KB."},
            {"builders", 0, 0, 32, "Threads that build land (0: chosen for this computer)."},
    };
    private static final Properties CHANGED = new Properties(), SESSION = new Properties();
    private static Path path;
    private static boolean fresh, dirty;
    private static volatile long revision;
    public static long revision() { return revision; }
    public static boolean fresh() { return fresh; }

    /** Sliders can emit a value on each mouse move. Save once on release, close or hand-over. */
    public static synchronized void edit(String key, String value) {
        if (java.util.Objects.equals(CHANGED.getProperty(key), value)) return;
        if (value == null) CHANGED.remove(key); else CHANGED.setProperty(key, value);
        Feature feature = Feature.byId(key);
        if (feature != null && (feature.group.equals("menu") || feature.group.equals("controls"))) {
            feature.on = feature.available() && flag(feature) && !Boolean.getBoolean("antimatter.safe");
        }
        dirty = true;
        revision++;
    }

    public static synchronized void flush() {
        if (dirty && path != null) save();
    }

    private Config() {
    }

    /** Reads the file once, then -Dantimatter.set=a=b,c=d on top (this session only). */
    public static synchronized void load(Path folder) {
        if (path != null) return;
        path = folder.resolve(FILE);
        fresh = !Files.isRegularFile(path);
        try {
            if (Files.exists(path)) {
                Reader r = Files.newBufferedReader(path);
                try { CHANGED.load(r); } finally { r.close(); }
            }
        } catch (Exception e) {
            Log.warn("Could not read " + path + ": " + e);
        }
        for (String s : System.getProperty("antimatter.set", "").split(",")) {
            int i = s.indexOf('=');
            if (i > 0) SESSION.setProperty(s.substring(0, i).trim(), s.substring(i + 1).trim());
        }
        boolean safe = Boolean.getBoolean("antimatter.safe");
        for (Feature f : Feature.values()) f.on = f.available() && !safe && flag(f);
        if (!Feature.GL.on) for (Feature f : new Feature[]{Feature.BATCH, Feature.MODELS, Feature.TERRAIN, Feature.WALK, Feature.FACES, Feature.CLOUDS}) f.on = false; // they draw through it
        remember();
        if (!Files.exists(path)) save();
        revision++;
    }

    public static Path directory() { return path.getParent(); }

    private static String value(String key) {
        String v = SESSION.getProperty(key);
        return v != null ? v : CHANGED.getProperty(key);
    }

    private static boolean flag(Feature f) {
        String v = value(f.id);
        return v == null ? f.normally : v.trim().equalsIgnoreCase("true") || v.trim().equalsIgnoreCase("on");
    }

    private static final Properties start = new Properties();
    private static volatile long checked = -1;
    private static boolean pending;

    public static final class Limit {
        public final String key, help;
        public final int initial, min, max;
        Limit(Object[] row) {
            key = (String) row[0];
            initial = (Integer) row[1];
            min = (Integer) row[2];
            max = (Integer) row[3];
            help = (String) row[4];
        }
    }

    public static java.util.List<Limit> limits() {
        java.util.List<Limit> result = new java.util.ArrayList<>();
        for (Object[] n : NUMBERS) result.add(new Limit(n));
        return result;
    }

    private static void remember() {
        for (Object[] row : NUMBERS) {
            String key = (String) row[0];
            start.setProperty(key, Integer.toString(number(key)));
        }
        for (Feature f : Feature.values()) start.setProperty(f.id, Boolean.toString(wanted(f)));
    }

    public static boolean changed(String key) {
        if (!start.containsKey(key)) return false;
        Feature feature = Feature.byId(key);
        if (feature != null && (feature.group.equals("controls") || feature.group.equals("menu"))) return false;
        String now = feature != null ? Boolean.toString(wanted(feature)) : Integer.toString(number(key));
        return !start.getProperty(key).equals(now);
    }

    public static boolean pending() {
        long r = revision;
        if (r != checked) {
            pending = start.stringPropertyNames().stream().anyMatch(Config::changed);
            checked = r;
        }
        return pending;
    }

    public static int number(String key) {
        for (Object[] n : NUMBERS) if (n[0].equals(key)) {
            try {
                return Math.max((Integer) n[2], Math.min((Integer) n[3], Integer.parseInt(value(key).trim())));
            } catch (RuntimeException unset) {
                return (Integer) n[1];
            }
        }
        throw new IllegalArgumentException(key);
    }

    /** What the file says, which counts from the next start on. */
    public static synchronized boolean wanted(Feature f) {
        String v = CHANGED.getProperty(f.id);
        return v == null ? f.normally : v.trim().equalsIgnoreCase("true");
    }

    public static synchronized void set(Feature f, boolean on) {
        if (on == f.normally) CHANGED.remove(f.id); else CHANGED.setProperty(f.id, String.valueOf(on));
        revision++;
        save();
    }

    public static synchronized void set(String key, String v) {
        if (v == null) CHANGED.remove(key); else CHANGED.setProperty(key, v);
        revision++;
        save();
    }

    public static synchronized String text(String key, String normally) {
        String v = value(key);
        return v == null ? normally : v;
    }

    /** The switches that decide which patches the game gets, for the edition without a loader. */
    public static String patchKey() {
        StringBuilder b = new StringBuilder();
        Set<String> seen = new TreeSet<String>();
        for (Feature f : Feature.values()) if (seen.add(f.group)) b.append(f.group).append(Feature.group(f.group) ? "+" : "-");
        return b.toString();
    }

    private static void save() {
        StringBuilder b = new StringBuilder("# Antimatter. Only changed settings are active lines; the others show the normal value.\n\n");
        Set<String> known = new HashSet<String>();
        for (Feature f : Feature.values()) {
            if (!f.available()) continue;
            String v = CHANGED.getProperty(f.id);
            known.add(f.id);
            b.append("# ").append(f.text).append('\n').append(v == null ? "#" + f.id + "=" + f.normally : f.id + "=" + v).append("\n\n");
        }
        for (Object[] n : NUMBERS) {
            String v = CHANGED.getProperty((String) n[0]);
            known.add((String) n[0]);
            b.append("# ").append(n[4]).append('\n').append(v == null ? "#" + n[0] + "=" + n[1] : n[0] + "=" + v).append("\n\n");
        }
        for (String k : CHANGED.stringPropertyNames()) if (!known.contains(k)) b.append(k).append('=').append(CHANGED.getProperty(k)).append('\n');
        try {
            Files.createDirectories(path.getParent());
            Path part = path.resolveSibling(FILE + ".part");
            Files.write(part, b.toString().getBytes("ISO-8859-1"));
            Files.move(part, path, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            Log.warn("Could not write " + path + ": " + e);
        }
    }
}
