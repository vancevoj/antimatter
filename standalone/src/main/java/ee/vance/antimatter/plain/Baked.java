package ee.vance.antimatter.plain;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** What was found out while the patches were applied to the game (written by install.Verdicts into the game jar). */
public final class Baked {
    private static final Map<String, List<String>> PATCHES = new HashMap<>();
    private static final Set<String> OFF = new HashSet<>(), START = new HashSet<>(), FREE = new HashSet<>();
    private static String audit = "", walk = "";

    static {
        try (var in = Baked.class.getResourceAsStream("/antimatter-patched.txt")) {
            if (in != null) {
                for (String l : new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList()) {
                    int i = l.indexOf(' ');
                    String v = l.substring(i + 1);
                    switch (l.substring(0, i)) {
                        case "off" -> OFF.add(v);
                        case "start" -> START.add(v);
                        case "free" -> FREE.add(v);
                        case "audit" -> audit = v;
                        case "walk" -> walk = v;
                        case "patched" -> {
                            String[] p = v.split(" ");
                            PATCHES.put(p[0], List.of(p).subList(1, p.length));
                        }
                        default -> { }
                    }
                }
            }
        } catch (Exception e) {
            Log.warn("The patch record is unreadable: " + e);
        }
    }

    private Baked() {
    }

    /** Before the game starts: features whose patches did not fit stay off. */
    static void apply() {
        for (Feature f : Feature.values()) {
            if (OFF.contains(f.name())) Guard.disable(f, "a patch did not fit this version of Minecraft");
        }
        ee.vance.antimatter.core.SectionWalkProof.restore(walk.equals("null") ? null : walk);
        Log.info("Patches: " + audit);
    }

    /** Whether the next start, with the switches as they are now, can use the game jar as it is. */
    static boolean fits() {
        for (Feature f : Feature.values()) if (!FREE.contains(f.name()) && f.on() != START.contains(f.name())) return false;
        return true;
    }

    /** Whether the settings ask for other patches than the game jar holds; the launcher prepares it again then. */
    static boolean current() {
        for (Feature f : Feature.values()) if (!FREE.contains(f.name()) && f.onAtStart() != START.contains(f.name())) return false;
        return true;
    }
}
