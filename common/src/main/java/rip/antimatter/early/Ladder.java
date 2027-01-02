package rip.antimatter.early;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The settings {@link Goal#GRAPHICS} may raise on one computer, from what Performance sets there (never less) to the best that makes sense. Every step
 * has a price, as a share of the work of a frame at the lowest steps, and says how much of it one sees. The prices were measured one by
 * one on a graphics card of the middle class and on integrated graphics (29 December); a computer's own prices are learned from what a frame
 * really costs ({@link Reach}).
 */
public final class Ladder {
    /**
     * One setting. {@code live}: it changes from one frame to the next. All others rebuild the world or load textures, so they change only at the
     * start, in menus and before a world is joined.
     *
     * @param cpu   and {@code gpu}: the price of each value as a share of the work at the lowest values
     * @param sight how much better the picture is with it, 0 for the first
     */
    public static final class Knob {
        private final String key;
        private final boolean live;
        private final String[] values;
        private final double[] cpu;
        private final double[] gpu;
        private final double[] sight;

        public Knob(String key, boolean live, String[] values, double[] cpu, double[] gpu, double[] sight) {
            this.key = key;
            this.live = live;
            this.values = values;
            this.cpu = cpu;
            this.gpu = gpu;
            this.sight = sight;
        }

        public String key() { return key; }
        public boolean live() { return live; }
        public String[] values() { return values; }
        public double[] cpu() { return cpu; }
        public double[] gpu() { return gpu; }
        public double[] sight() { return sight; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Knob)) return false;
            Knob that = (Knob) value;
            return java.util.Objects.equals(this.key, that.key)
                    && this.live == that.live
                    && java.util.Objects.equals(this.values, that.values)
                    && java.util.Objects.equals(this.cpu, that.cpu)
                    && java.util.Objects.equals(this.gpu, that.gpu)
                    && java.util.Objects.equals(this.sight, that.sight);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.key, this.live, this.values, this.cpu, this.gpu, this.sight);
        }

        /** The quality of a pack: another set of programs, seen by everybody when it changes, and made beside the frames for seconds, and then one frame is late. */
        public boolean slow() {
            return key.startsWith(Goal.PACK);
        }

        /** How many pixels the world is drawn with. It changes from one frame to the next and costs nothing to change, so it is what answers first when frames are late. */
        public boolean size() {
            return key.equals(HardwareDefaults.SCALE_KEY);
        }

        public int of(String value) {
            for (int i = 0; i < values.length; i++) if (values[i].equals(value)) return i;
            return -1;
        }

        /** The step that comes closest: the same value, else the nearest number, else the first one. */
        private int near(String value) {
            int same = of(value);
            if (same >= 0) return same;
            try {
                double v = Double.parseDouble(value), least = Double.MAX_VALUE;
                int best = 0;
                for (int i = 0; i < values.length; i++) {
                    if (values[i].equals("off")) continue;
                    double off = Math.abs(Double.parseDouble(values[i]) - v);
                    if (off < least) {
                        least = off;
                        best = i;
                    }
                }
                return best;
            } catch (NumberFormatException words) {
                return 0;
            }
        }

        /** Only this value is left, with the price of the step that comes closest. */
        private Knob only(String value, double more) {
            int i = near(value);
            return new Knob(key, live, new String[]{value}, new double[]{cpu[i] + more}, new double[]{gpu[i] + more}, new double[]{sight[i]});
        }
    }

    public final List<Knob> knobs = new ArrayList<>();
    /** What has one value for this goal, whatever it costs. */
    public final Map<String, String> fixed = new LinkedHashMap<>();

    /**
     * @param row    what Performance sets on this computer, null when the graphics device is not known
     * @param modern 26.4.1, where Fancy is several settings
     * @param pack   a shader pack draws
     * @param land   Distant Land is on: it shows what lies behind the chunks, so they need not go as far
     */
    public Ladder(DeviceTable row, boolean modern, boolean pack, boolean land, long heap) {
        this(row, modern, pack, land, heap, null);
    }

    /** @param ours the name of the pack that draws, if it is one of ours with levels of quality, or null */
    public Ladder(DeviceTable row, boolean modern, boolean pack, boolean land, long heap, String ours) {
        boolean card = row != null && (row.tier() == DeviceTable.Tier.DISCRETE_HIGH || row.tier() == DeviceTable.Tier.DISCRETE || row.tier() == DeviceTable.Tier.IGPU_HIGH);
        int least = row == null ? 8 : row.renderDistance(), most = land ? Math.max(least, 16) : 32;
        // The chunks themselves have to fit into the game's memory.
        most = Math.min(most, heap <= 0 || heap < 2L << 30 ? least : heap < 3L << 30 ? Math.max(least, 12) : heap < 5L << 30 ? 20 : heap < 7L << 30 ? 26 : 32);
        area = card ? .0012 : .0025;
        List<String> d = new ArrayList<>();
        for (int r = least; r <= most; r += 2) d.add(Integer.toString(r));
        double[] price = new double[d.size()], sight = new double[d.size()];
        for (int i = 0; i < price.length; i++) {
            int r = least + 2 * i;
            price[i] = area * (r * r - least * least);
            // Every chunk further is worth less than the one before: what is far is small.
            sight[i] = (land ? .5 : 1) * 60 * (Math.log(r) - Math.log(least));
        }
        knobs.add(new Knob("renderDistance", false, d.toArray(new String[0]), price, price, sight));
        int least2 = Math.min(row == null ? 8 : row.simulationDistance(), DeviceTable.MOST_SIMULATION_DISTANCE);
        fixed.put("simulationDistance", Integer.toString(card ? DeviceTable.MOST_SIMULATION_DISTANCE : least2));
        fixed.put(Goal.LIMIT, Goal.UNLIMITED);
        fixed.put("enableVsync", "true");
        fixed.put("mipmapLevels", "4");
        fixed.put("entityShadows", "true");
        if (modern) {
            fixed.put("cutoutLeaves", "true");
            fixed.put("vignette", "true");
            fixed.put("weatherRadius", "10");
            knobs.add(new Knob("textureFiltering", false, new String[]{"NONE", "RGSS"}, new double[]{0, 0}, card ? new double[]{0, .21} : new double[]{0, .13}, new double[]{0, 14}));
            if (!pack) knobs.add(new Knob("improvedFog", true, new String[]{"false", "true"}, new double[]{0, 0}, new double[]{0, .067}, new double[]{0, 6}));
        } else {
            boolean plain = row != null && row.graphics() == DeviceTable.FAST;
            if (plain) knobs.add(new Knob("graphicsMode", false, new String[]{"FAST", "FANCY"}, new double[]{0, .02}, new double[]{0, .08}, new double[]{0, 22}));
            else fixed.put("graphicsMode", "FANCY");
        }
        int clouds = row == null ? 1 : row.clouds();
        String[] c = {"OFF", "FAST", "FANCY"};
        double[] cg = {0, card ? .023 : .049, card ? .031 : .075}, cs = {0, 12, 18};
        if (clouds < 2) knobs.add(new Knob("renderClouds", true, java.util.Arrays.copyOfRange(c, clouds, 3), new double[3 - clouds], less(cg, clouds), less(cs, clouds)));
        else fixed.put("renderClouds", "FANCY");
        if (row != null && row.particles() != DeviceTable.PARTICLES_ALL) knobs.add(new Knob("particles", true, new String[]{"DECREASED", "ALL"}, new double[]{0, .02}, new double[]{0, .02}, new double[]{0, 7}));
        else fixed.put("particles", "ALL");
        knobs.add(new Knob("entityDistanceScaling", true, new String[]{"1.0", "1.25", "1.5"}, new double[]{0, .02, .045}, new double[]{0, .01, .025}, new double[]{0, 2, 3.5}));
        int blend = row == null ? 2 : row.biomeBlend();
        // It costs nothing in a frame, only when chunks are built.
        fixed.put("biomeBlendRadius", Integer.toString(card ? 5 : Math.max(blend, 2)));
        // Each picture drawn anew, with a pack too, and in its full size as long as there is time for it. In a place that is too much for the graphics card a smaller picture, enlarged and
        // sharpened, is missed less than late frames or a pack without shadows, and the next moment it is the full one again.
        fixed.putAll(Goal.plain());
        fixed.remove(HardwareDefaults.SCALE_KEY);
        String[] sizes = pack ? new String[]{"66", "75", "90", "off"} : new String[]{"75", "90", "off"};
        double[] worth = new double[sizes.length];
        for (int i = 0; i < worth.length; i++) worth[i] = 260 * (part(sizes[i]) - part(sizes[0]));
        pixels = pack ? .8 : .5;
        knobs.add(new Knob(HardwareDefaults.SCALE_KEY, true, sizes, new double[sizes.length], new double[sizes.length], worth));
        fixed.put(HardwareDefaults.FOG_KEY, "true");
        // The leaves inside a tree are drawn too. Where frames get too long for it, they are what goes first.
        knobs.add(new Knob(HardwareDefaults.LEAF_KEY, false, new String[]{"true", "false"}, new double[]{0, card ? .02 : .04}, new double[]{0, card ? .06 : .12}, new double[]{0, 20}));
        // Low has no shadows of the sun and no light in the air: the largest step of all. High is the same picture with finer clouds and reflections.
        // This means another set of programs. It is made beside the frames, but the change itself costs one
        // late frame (measured: 8 to 19 ms on 26.4.1, 11 to 40 on 1.21.1), so it waits for a menu or the next world.
        if (pack && ours != null) knobs.add(new Knob(Goal.PACK + ours, false, new String[]{"low", "medium", "high"}, new double[]{0, .1, .3}, new double[]{0, .35, .7}, new double[]{0, 60, 65}));
    }

    /** What a chunk further costs, by the area it adds. */
    private final double area;

    /** What the player has locked stays: one value and nothing to choose. Everything else is planned around what it costs. */
    public Ladder keep(Map<String, String> locks) {
        for (int i = 0; i < knobs.size(); i++) {
            Knob k = knobs.get(i);
            String v = locks.get(k.key);
            if (v == null) continue;
            double more = 0;
            if (k.key.equals("renderDistance")) {   // farther or nearer than this preset would ever go: its price follows the area
                double r = Double.parseDouble(v), n = Double.parseDouble(k.values[k.near(v)]);
                more = area * (r * r - n * n);
            }
            knobs.set(i, k.only(v, more));
        }
        fixed.replaceAll((k, v) -> locks.getOrDefault(k, v));
        return this;
    }

    /** All that this preset sets here, by name. */
    public Set<String> keys() {
        Set<String> out = new java.util.LinkedHashSet<>(fixed.keySet());
        for (Knob k : knobs) out.add(k.key);
        return out;
    }

    /** What follows the number of pixels in the work of the graphics card, as a share. */
    private double pixels;

    private static double part(String size) {
        return size.equals("off") || size.equals("auto") ? 1 : Integer.parseInt(size) / 100.;
    }

    private static double[] less(double[] all, int from) {
        double[] out = new double[all.length - from];
        for (int i = 0; i < out.length; i++) out[i] = all[from + i] - all[from];
        return out;
    }

    /** What the size of the picture leaves of the work of the graphics card, 1 with every pixel drawn. */
    public double size(int[] at) {
        for (int i = 0; i < at.length; i++) {
            Knob k = knobs.get(i);
            if (k.size()) return 1 - pixels * (1 - part(k.values[at[i]]) * part(k.values[at[i]]));
        }
        return 1;
    }

    /** The work of the processor (0) or the graphics card (1) at these steps, as a multiple of the lowest ones with every pixel drawn. */
    public double work(int[] at, int side) {
        double sum = 1;
        for (int i = 0; i < at.length; i++) {
            Knob k = knobs.get(i);
            sum += (side == 0 ? k.cpu : k.gpu)[at[i]];
        }
        return side == 0 ? sum : sum * size(at);
    }

    /**
     * The best picture for a budget: one step after the other, always the one that shows the most for what it costs.
     *
     * @param base   the work of a frame at the lowest steps, processor and graphics card, in milliseconds
     * @param budget the milliseconds a frame may take
     * @param held   steps that stay as they are, by the place of the setting, or null
     */
    public int[] plan(double[] base, double budget, int[] held, Set<Integer> mayMove) {
        int[] at = new int[knobs.size()];
        for (int i = 0; i < at.length; i++) if (mayMove != null && !mayMove.contains(i)) at[i] = held[i];
        while (true) {
            int best = -1;
            double most = 0, now = Math.max(base[0] * work(at, 0), base[1] * work(at, 1));
            for (int i = 0; i < at.length; i++) {
                Knob k = knobs.get(i);
                if (mayMove != null && !mayMove.contains(i) || at[i] + 1 >= k.values.length) continue;
                at[i]++;
                double cost = Math.max(base[0] * work(at, 0), base[1] * work(at, 1));
                at[i]--;
                if (cost > budget) continue;
                double worth = (k.sight[at[i] + 1] - k.sight[at[i]]) / (Math.max(0, cost - now) + budget * .002);
                if (worth > most) {
                    most = worth;
                    best = i;
                }
            }
            if (best < 0) return at;
            at[best]++;
        }
    }

    /** Of what a frame may take, this much is planned on an estimate for what only a menu can take back. */
    private static final double CAREFUL = .7;

    /**
     * The first picture on a computer nobody has measured, from what a frame may cost there. What cannot go down again while somebody plays (how far the chunks go, the leaves inside trees)
     * is planned with room for a wrong estimate, and the best level of a pack waits for real numbers. The next menu gives what was held back.
     */
    public int[] first(double[] guess, double budget) {
        int[] at = plan(guess, CAREFUL * budget, null, null);
        Set<Integer> live = new java.util.HashSet<>();
        for (int i = 0; i < at.length; i++) {
            Knob k = knobs.get(i);
            if (k.slow()) at[i] = Math.min(at[i], 1);
            if (k.live()) live.add(i);
        }
        return plan(guess, budget, at, live);
    }

    /** The values of these steps, with the fixed ones. */
    public Map<String, String> values(int[] at) {
        Map<String, String> out = new LinkedHashMap<>(fixed);
        for (int i = 0; i < at.length; i++) out.put(knobs.get(i).key, knobs.get(i).values[at[i]]);
        return out;
    }

    /**
     * What a frame at the lowest steps costs a computer nobody has measured yet, in milliseconds: processor, graphics card. By its class, from the
     * few that were measured; the graphics card's with the number of pixels. For integrated graphics rather too much: the classes are wide (Benchmark reports: 3 to 21 ms at 1920 by 1080 in the
     * lowest one, all of it the graphics), what is too much stays until the next menu, and what is too little comes by itself once frames were measured.
     */
    public static double[] guess(DeviceTable.Tier tier, long windowPixels, boolean pack) {
        return guess(tier, windowPixels, pack, false);
    }

    /** @param ours one of the two packs of the add-on: they cost little more than the plain world */
    public static double[] guess(DeviceTable.Tier tier, long windowPixels, boolean pack, boolean ours) {
        double area = Math.max(.5, windowPixels / (2560. * 1440));
        double[] w;
        switch (tier) {
            case DISCRETE_HIGH: w = new double[]{.9, .75}; break;
            case DISCRETE: case IGPU_HIGH: w = new double[]{1.4, 1.5}; break;
            case DISCRETE_LOW: w = new double[]{2, 4}; break;
            case IGPU_MID: w = new double[]{3, 9}; break;
            case IGPU_LOW: w = new double[]{6, 20}; break;
            case UNKNOWN: w = new double[]{3, 6}; break;
            default: throw new AssertionError(tier);
        }
        double share = pack ? .85 : .5;
        return new double[]{w[0] * (pack ? 1.3 : 1), w[1] * (ours ? 1.2 : pack ? 5 : 1) * (1 - share + share * area)};
    }
}
