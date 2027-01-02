package rip.antimatter.land;

import rip.antimatter.early.Old;

import rip.antimatter.core.Log;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the ground of every biome looks like, learned from the chunks the player really sees: the colour of the ground, how
 * much of it is under trees, how high and which colour those are. Land from the seed is painted with it. So biomes of
 * mods and the pictures of resource packs come out right without a list of blocks. The game's own biomes are known from the start:
 * a table comes along, made with the same means from the game's own worlds, and what is seen refines it. It
 * counts only while blocks have the game's own colours. Until any other biome was seen once, a guess stands in.
 */
public final class LandLook {
    /** Means of what was seen. {@code trees}: share of the columns under leaves. {@code grassy}: share of grass on earth. */
    public static final class Biome {
        private final double weight;
        private final double r;
        private final double g;
        private final double b;
        private final double grassy;
        private final double trees;
        private final double height;
        private final double tr;
        private final double tg;
        private final double tb;

        public Biome(double weight, double r, double g, double b, double grassy, double trees, double height, double tr, double tg, double tb) {
            this.weight = weight;
            this.r = r;
            this.g = g;
            this.b = b;
            this.grassy = grassy;
            this.trees = trees;
            this.height = height;
            this.tr = tr;
            this.tg = tg;
            this.tb = tb;
        }

        public double weight() { return weight; }
        public double r() { return r; }
        public double g() { return g; }
        public double b() { return b; }
        public double grassy() { return grassy; }
        public double trees() { return trees; }
        public double height() { return height; }
        public double tr() { return tr; }
        public double tg() { return tg; }
        public double tb() { return tb; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Biome)) return false;
            Biome that = (Biome) value;
            return java.util.Objects.equals(this.weight, that.weight)
                    && java.util.Objects.equals(this.r, that.r)
                    && java.util.Objects.equals(this.g, that.g)
                    && java.util.Objects.equals(this.b, that.b)
                    && java.util.Objects.equals(this.grassy, that.grassy)
                    && java.util.Objects.equals(this.trees, that.trees)
                    && java.util.Objects.equals(this.height, that.height)
                    && java.util.Objects.equals(this.tr, that.tr)
                    && java.util.Objects.equals(this.tg, that.tg)
                    && java.util.Objects.equals(this.tb, that.tb);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.weight, this.r, this.g, this.b, this.grassy, this.trees, this.height, this.tr, this.tg, this.tb);
        }

        static final Biome NONE = new Biome(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

        public int ground() {
            return colour(r, g, b);
        }

        public int tree() {
            return colour(tr, tg, tb);
        }

        private static int colour(double r, double g, double b) {
            return part(r) << 16 | part(g) << 8 | part(b);
        }

        private static int part(double v) {
            return Old.clamp(Math.round(v), 0, 255);
        }
    }

    /** From so many columns on a biome counts as known. */
    private static final double ENOUGH = 256, MOST = 1 << 15;
    private static final int VERSION = 1;
    /** As if so many columns of a biome in the table had been seen: eight chunks. */
    private static final double TABLE = 2048;
    private static final String RESOURCE = "/antimatter/land/biomes.txt";
    private final Map<String, Biome> biomes = new ConcurrentHashMap<>();
    private final Path file;
    private volatile boolean changed;
    private final Map<String, Biome> table = new java.util.HashMap<>();
    private final Map<String, Integer> blocks = new java.util.HashMap<>();
    /** The table counts. */
    private volatile boolean own;

    /** @param own the textures are the game's own as far as one can tell, see {@link #check} */
    public LandLook(Path file, boolean own) {
        this(file, own, table());
    }

    LandLook(Path file, boolean own, List<String> table) {
        this.file = file;
        this.own = own;
        for (String line : table) {
            String[] p = line.split(" ");
            if (p.length == 3 && p[0].equals("block")) blocks.put(p[1], Integer.parseInt(p[2], 16));
            else if (p.length == 11) this.table.put(p[0], biome(p, TABLE));
        }
        if (!Files.isRegularFile(file)) return;
        try {
            List<String> lines = Files.readAllLines(file);
            if (lines.isEmpty() || !lines.get(0).equals("version " + VERSION)) return;
            for (String line : lines.subList(1, lines.size())) {
                String[] p = line.split(" ");
                if (p.length != 11) continue;
                biomes.put(p[0], biome(p, Double.parseDouble(p[1])));
            }
        } catch (IOException | NumberFormatException e) {
            Log.warn("Distant land: the look of the biomes is learned anew (" + e + ")");
        }
    }

    private static List<String> table() {
        if (Boolean.getBoolean("antimatter.land.learn")) return Old.list();
        try (java.io.InputStream in = LandLook.class.getResourceAsStream(RESOURCE)) {
            return in == null ? Old.list() : new java.io.BufferedReader(new java.io.InputStreamReader(in, StandardCharsets.UTF_8)).lines().collect(java.util.stream.Collectors.toList());
        } catch (IOException e) {
            return Old.list();
        }
    }

    private static Biome biome(String[] p, double weight) {
        double[] v = new double[10];
        for (int i = 1; i < 10; i++) v[i] = Double.parseDouble(p[i + 1]);
        // Learned before 0.6.0: with the snow on its trees mixed into their colour.
        int leaves = LandPaint.uncovered(Biome.colour(v[7], v[8], v[9]));
        for (int i = 0; leaves >= 0 && i < 3; i++) v[7 + i] = leaves >> 16 - 8 * i & 255;
        return new Biome(weight, v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9]);
    }

    /**
     * Whether blocks look here as they did where the table was made. With another resource pack they do not, and everything is learned.
     *
     * @param colour the colour of a block's top, -1: not known yet
     * @return false: ask again later. Whoever gets true looks at {@link #own()}
     */
    public boolean check(java.util.function.ToIntFunction<String> colour) {
        boolean same = true;
        for (Map.Entry<String, Integer> e : blocks.entrySet()) {
            int c = colour.applyAsInt(e.getKey()), t = e.getValue();
            if (c == -1) return false;
            for (int s = 0; s < 24; s += 8) same &= Math.abs((c >> s & 255) - (t >> s & 255)) <= 3;
        }
        own = same;
        return true;
    }

    public boolean own() {
        return own;
    }

    /** What is known about a biome, or null. */
    public Biome of(String biome) {
        Biome b = biomes.get(biome);
        return b != null && b.weight >= ENOUGH ? b : own ? table.get(biome) : null;
    }

    /**
     * Learns from a chunk that was seen.
     *
     * @param names the biome of each of its columns
     * @return true when a biome has become known by this
     */
    public boolean learn(long[] columns, String[] names) {
        Map<String, double[]> sums = new java.util.HashMap<>();
        for (int i = 0; i < names.length; i++) {
            long c = columns[i];
            int kind = LandColumn.kind(c);
            if (kind != LandColumn.GROUND && kind != LandColumn.TREE) continue;
            double[] s = sums.computeIfAbsent(names[i], n -> new double[10]);
            int rgb = LandColumn.rgb(c), at = kind == LandColumn.TREE ? 5 : 0;
            s[at]++;
            s[at + 1] += rgb >> 16 & 255;
            s[at + 2] += rgb >> 8 & 255;
            s[at + 3] += rgb & 255;
            s[at + 4] += kind == LandColumn.TREE ? LandColumn.top(c) - LandColumn.ground(c) : LandColumn.grassy(c) ? 1 : 0;
        }
        boolean news = false;
        for (Map.Entry<String, double[]> e : sums.entrySet()) {
            boolean before = of(e.getKey()) != null;
            Biome start = own ? table.getOrDefault(e.getKey(), Biome.NONE) : Biome.NONE;
            biomes.compute(e.getKey(), (n, old) -> add(old == null ? start : old, e.getValue()));
            news |= !before && of(e.getKey()) != null;
        }
        if (!sums.isEmpty()) changed = true;
        return news;
    }

    private static Biome add(Biome o, double[] s) {
        double seen = s[0] + s[5], w = Math.min(o.weight, MOST), ground = w * (1 - o.trees), trees = w * o.trees, g = ground + s[0], t = trees + s[5];
        return new Biome(w + seen, mean(o.r, ground, s[1], g), mean(o.g, ground, s[2], g), mean(o.b, ground, s[3], g), mean(o.grassy, ground, s[4], g), t / (w + seen),
                mean(o.height, trees, s[9], t), mean(o.tr, trees, s[6], t), mean(o.tg, trees, s[7], t), mean(o.tb, trees, s[8], t));
    }

    private static double mean(double old, double weight, double sum, double all) {
        return all <= 0 ? old : (old * weight + sum) / all;
    }

    public void save() {
        if (!changed) return;
        changed = false;
        List<String> lines = new ArrayList<>();
        lines.add("version " + VERSION);
        biomes.forEach((n, b) -> lines.add(String.join(" ", n, "" + (float) b.weight, "" + (float) b.r, "" + (float) b.g, "" + (float) b.b, "" + (float) b.grassy, "" + (float) b.trees, "" + (float) b.height,
                "" + (float) b.tr, "" + (float) b.tg, "" + (float) b.tb)));
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            Log.warn("Distant land: the look of the biomes is not saved: " + e);
        }
    }
}
