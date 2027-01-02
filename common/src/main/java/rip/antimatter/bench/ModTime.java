package rip.antimatter.bench;

import rip.antimatter.probe.Forensics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Which mods the game's own thread works for during one test: a look at what it does twenty times a second. Ids of mods and shares, nothing else. */
final class ModTime {
    private static final int EVERY = 50, MOST = 6, FEW = 40;
    private static final double SMALL = .03;
    private final Map<String, Integer> seen = new HashMap<>();
    private int looks;
    private volatile boolean over;

    /** Looks at {@code game} until {@link #end}. */
    static ModTime of(Thread game) {
        ModTime t = new ModTime();
        Thread looker = new Thread(() -> t.watch(game), "Antimatter benchmark mods");
        looker.setDaemon(true);
        looker.start();
        return t;
    }

    private void watch(Thread game) {
        try {
            Forensics.know();
            while (!over && game.isAlive()) {
                Thread.sleep(EVERY);
                look(Forensics.worker(game.getStackTrace()));
            }
        } catch (InterruptedException | RuntimeException | LinkageError e) {
            // the report does without it
        }
    }

    synchronized void look(String mod) {
        if (over) return;
        looks++;
        if (mod != null) seen.merge(mod, 1, Integer::sum);
    }

    void end() {
        over = true;
    }

    /** The mods with the largest shares, largest first. Empty after too few looks. */
    synchronized List<Map<String, Object>> values() {
        List<Map<String, Object>> out = new ArrayList<>();
        if (looks < FEW) return out;
        seen.entrySet().stream().filter(e -> e.getValue() >= SMALL * looks && e.getKey().matches("[\\w.-]{1,100}"))
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).limit(MOST).forEach(e -> {
                    TreeMap<String, Object> row = new TreeMap<String, Object>();
                    row.put("id", e.getKey());
                    row.put("share", Samples.round((double) e.getValue() / looks));
                    out.add(row);
                });
        return out;
    }
}
