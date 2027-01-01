package ee.vance.antimatter.early;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * The per-pack verdict of the faithfulness check (Vance's rule: with a menu mod in the pack, the early window shows the
 * pack's own screen faithfully or nothing at all): the early FancyMenu render compared with the real title once it has
 * settled. The active layouts are selected before starting the early window.
 */
public final class CustomMenus {
    private CustomMenus() {
    }

    // ---------------------------------------------------------------- verdict

    /** The last faithfulness check of this pack's early FancyMenu title, or null. */
    record Verdict(String fingerprint, boolean pass, String summary) {
    }

    static final String TITLE = "fancy-verdict.txt", LOADING = "fancy-loading-verdict.txt";

    static Verdict read(Path dir) {
        return read(dir, TITLE);
    }

    static Verdict read(Path dir, String name) {
        try {
            Path f = dir.resolve(name);
            if (!Files.isRegularFile(f)) {
                return null;
            }
            Map<String, String> kv = new TreeMap<>();
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    kv.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
            return new Verdict(kv.getOrDefault("fingerprint", ""), "pass".equals(kv.get("result")), kv.getOrDefault("summary", ""));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static void write(Path dir, Verdict v) {
        write(dir, TITLE, v);
    }

    static void write(Path dir, String name, Verdict v) {
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(name + ".tmp");
            Files.writeString(tmp, "# Antimatter: the early FancyMenu render compared with the real screen (pass: shown early from the next launch)\n"
                    + "fingerprint=" + v.fingerprint() + "\nresult=" + (v.pass() ? "pass" : "fail") + "\nsummary=" + v.summary()
                    + "\ndate=" + java.time.LocalDateTime.now() + "\n", StandardCharsets.UTF_8);
            Files.move(tmp, dir.resolve(name), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Instant.log("could not write the FancyMenu verdict: " + e);
        }
    }

    /**
     * What the verdict is for: the launch fingerprint (mods, resource packs, visual options, versions) plus FancyMenu's
     * layouts and assets and Antimatter's own early renderer version.
     */
    static String fingerprint(String launchFingerprint, Path game) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(("r" + FancyTitle.RENDERER_VERSION + " " + launchFingerprint).getBytes(StandardCharsets.UTF_8));
            // Contents and sizes only: FancyMenu rewrites its options, themes and variables on every launch (the first
            // pack run's verdict did not apply to the second when their times were part of this).
            Path fm = game.resolve("config").resolve("fancymenu");
            listing(md, fm.resolve("customization"), true);
            for (String sub : new String[]{"assets", "slideshows", "panoramas"}) {
                listing(md, fm.resolve(sub), false);
            }
            Path opt = fm.resolve("options.txt");
            if (Files.isRegularFile(opt)) {
                for (String line : Files.readAllLines(opt, StandardCharsets.UTF_8)) {
                    if (line.trim().startsWith("S:global_button_")) {
                        md.update(line.trim().getBytes(StandardCharsets.UTF_8));
                    }
                }
            }
            Path rpo = game.resolve("config").resolve("resourcepackoverrides.json");
            if (Files.isRegularFile(rpo)) {
                md.update(Files.readAllBytes(rpo));
            }
            byte[] h = md.digest();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                sb.append(String.format("%02x", h[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static void listing(MessageDigest md, Path d, boolean contents) throws Exception {
        if (!Files.isDirectory(d)) {
            return;
        }
        TreeMap<String, String> files = new TreeMap<>();
        try (var walk = Files.walk(d)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                if (Files.isRegularFile(p)) {
                    String v = String.valueOf(Files.size(p));
                    if (contents) {
                        byte[] h = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p));
                        v += "/" + java.util.HexFormat.of().formatHex(h, 0, 8);
                    }
                    files.put(d.relativize(p).toString(), v);
                }
            }
        }
        md.update((d.getFileName() + ":" + files).getBytes(StandardCharsets.UTF_8));
    }

    // ---------------------------------------------------------------- the check

    /** Result of one comparison: pixels whose colour differs by more than {@link #TOLERANCE} in a channel. */
    record Check(boolean pass, int differing, int total, int badTiles, int[] box, String summary) {
    }

    /** Per channel; image filtering and text edges differ by less than this between two renderers of the same screen. */
    static final int TOLERANCE = 40;
    /** A 16 x 16 tile counts as wrong when this share of its pixels differs (something missing, moved or extra). */
    static final double TILE_SHARE = 0.25;
    /** Pass: at most this share of all pixels differs and at most this many tiles are wrong. */
    static final double MAX_SHARE = 0.01;
    static final int MAX_BAD_TILES = 3;

    /** Compares two RGBA images of the same size (bottom-up rows, as read back from GL), ignoring the bottom bar rows. */
    static Check compare(java.nio.ByteBuffer real, java.nio.ByteBuffer ours, int w, int h, int skipRows) {
        return compare(real, ours, w, h, skipRows, java.util.List.of());
    }

    /** Same, leaving out rectangles (window pixels x0, y0, x1, y1, top-down): animated images. */
    static Check compare(java.nio.ByteBuffer real, java.nio.ByteBuffer ours, int w, int h, int skipRows, java.util.List<int[]> masks) {
        boolean[] skip = new boolean[w * h];
        for (int[] m : masks) {
            for (int ty = Math.max(0, m[1]); ty < Math.min(h, m[3]); ty++) {
                for (int x = Math.max(0, m[0]); x < Math.min(w, m[2]); x++) {
                    skip[(h - 1 - ty) * w + x] = true;
                }
            }
        }
        int differing = 0, total = 0, x0 = w, y0 = h, x1 = -1, y1 = -1;
        int tw = (w + 15) / 16, th = (h + 15) / 16;
        int[] tileDiff = new int[tw * th], tileAll = new int[tw * th];
        for (int y = skipRows; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int o = (y * w + x) * 4;
                if (skip[y * w + x]) {
                    continue;
                }
                int d = Math.max(Math.abs((real.get(o) & 0xFF) - (ours.get(o) & 0xFF)),
                        Math.max(Math.abs((real.get(o + 1) & 0xFF) - (ours.get(o + 1) & 0xFF)), Math.abs((real.get(o + 2) & 0xFF) - (ours.get(o + 2) & 0xFF))));
                int t = (y / 16) * tw + x / 16;
                tileAll[t]++;
                total++;
                if (d > TOLERANCE) {
                    differing++;
                    tileDiff[t]++;
                    int ty = h - 1 - y;
                    x0 = Math.min(x0, x);
                    x1 = Math.max(x1, x);
                    y0 = Math.min(y0, ty);
                    y1 = Math.max(y1, ty);
                }
            }
        }
        int bad = 0;
        for (int t = 0; t < tileAll.length; t++) {
            if (tileAll[t] > 0 && tileDiff[t] > tileAll[t] * TILE_SHARE) {
                bad++;
            }
        }
        double share = total == 0 ? 1 : (double) differing / total;
        boolean pass = share <= MAX_SHARE && bad <= MAX_BAD_TILES;
        String sum = String.format(Locale.ROOT, "%d of %d pixels differ by more than %d (%.3f%%), %d wrong 16x16 tiles%s",
                differing, total, TOLERANCE, share * 100, bad, x1 < 0 ? "" : ", box " + x0 + "," + y0 + " to " + x1 + "," + y1);
        return new Check(pass, differing, total, bad, new int[]{x0, y0, x1, y1}, sum);
    }
}
