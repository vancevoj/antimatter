package rip.antimatter.worldgen.surface;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.sim.ForeignMixins;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.MaterialSystem;
import net.minecraft.world.level.levelgen.material.condition.*;
import net.minecraft.world.level.levelgen.material.rule.*;
import net.minecraft.world.level.levelgen.placement.CaveSurface;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Minecraft's material rules of one chunk, asked once per stretch of a column instead of once per block. An answer comes
 * with the lowest height ({@link #low}) down to which it stays the same while the solid run goes on: every condition that
 * was looked at on the way raises that height to where its own answer could change (below a block the depth from above grows
 * by one per block, the depth to the ceiling shrinks by one, the water stays). Conditions that are not known here are
 * compiled by the game and hold for the one block.
 */
public final class Rules implements RuleEvaluator {
    static final int NONE = Integer.MIN_VALUE;
    final MaterialRuleContext context;
    private final Rule root;
    /** The question: block height, solid blocks from above and to the ceiling below (both counting this one), water height or MIN_VALUE. */
    int y, above, below, water;
    /** The answer holds down to this height. */
    int low;
    /** Of the column. */
    int x, z, column, surfaceDepth;
    private BlockState answer;
    private final Map<ResourceKey<NormalNoise>, FlatNoise> noises = new IdentityHashMap<>();

    /** Asked once, with the first new chunk: whether another mod changes what is written here in another form. */
    private static final class Hooks {
        static final boolean CLEAR = check();

        private static boolean check() {
            try {
                String base = "net.minecraft.world.level.", who = null;
                Map<String, Set<String>> taken = new java.util.LinkedHashMap<>();
                taken.put("levelgen.material.MaterialSystem", Set.of("buildSurface"));
                taken.put("chunk.LevelChunkSection", Set.of("setBlockState"));
                taken.put("chunk.PalettedContainer", Set.of("getAndSet", "getAndSetUnchecked"));
                for (String c : List.of("rule.BandlandsRule", "rule.BlockRule", "rule.ConditionRule", "rule.OreVeinRule", "rule.SequenceRule", "condition.AbovePreliminarySurfaceCondition", "condition.BiomeCondition", "condition.HoleCondition",
                        "condition.NoiseThresholdCondition", "condition.NotCondition", "condition.SteepCondition", "condition.StoneDepthCondition", "condition.TemperatureCondition", "condition.VerticalGradientCondition", "condition.WaterCondition", "condition.YCondition")) {
                    taken.put("levelgen.material." + c, Set.of("compile"));
                }
                for (var e : taken.entrySet()) if ((who = ForeignMixins.touching(base + e.getKey(), e.getValue())) != null) break;
                if (who != null) Guard.disable(Feature.WORLDGEN_SURFACE, "another mod changes how the surface of new land is made (" + who + ")");
                return who == null;
            } catch (Throwable t) {
                Guard.fail(Feature.WORLDGEN_SURFACE, t);
                return false;
            }
        }
    }

    private Rules(MaterialRule rule, MaterialRuleContext context) {
        this.context = context;
        Rule r = rule(rule);
        this.root = r == null ? new Fixed(null) : r;
    }

    /** The rules of a chunk, or null when they stay with the game. */
    public static Rules of(MaterialRule rule, MaterialRuleContext context) {
        if (!Feature.WORLDGEN_SURFACE.on() || !Hooks.CLEAR) return null;
        try {
            return new Rules(rule, context);
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_SURFACE, t);
            return null;
        }
    }

    /** Minecraft updates the context before calling the rule for each default block. */
    @Override
    public BlockState tryApply(int x, int y, int z) {
        int above = context.stoneDepthAbove();
        int below = context.stoneDepthBelow();
        int water = context.waterHeight();
        if (column == 0 || this.x != x || this.z != z) {
            this.x = x;
            this.z = z;
            surfaceDepth = context.surfaceDepth();
            column++;
        } else if (y < this.y && y >= low && this.water == water
                && above == this.above + (this.y - y) && below == this.below - (this.y - y)) {
            return answer;
        }
        this.y = y;
        this.above = above;
        this.below = below;
        this.water = water;
        low = NONE;
        answer = root.at(this);
        return answer;
    }

    private void until(int height) {
        if (height > low) low = height;
    }

    /** The game's biome lookup includes the blend at the edges of old chunks. */
    Holder<Biome> biome() {
        until(y);
        return context.getBiome();
    }

    // ---- rules

    abstract static class Rule {
        abstract BlockState at(Rules r);
    }

    /** null: never gives a block. */
    private Rule rule(MaterialRule rule) {
        return switch (rule) {
            case MaterialRule.HolderHolder h -> rule(h.holder().value());
            case BlockRule b -> new Fixed(b.resultState());
            case ConditionRule c -> {
                Test test = test(c.ifTrue());
                if (test == Always.NO) yield null;
                Rule then = rule(c.thenRun());
                yield then == null || test == Always.YES ? then : new If(test, then);
            }
            case SequenceRule s -> {
                List<Rule> all = new ArrayList<>();
                add(s, all);
                yield all.isEmpty() ? null : all.size() == 1 ? all.getFirst() : new First(all.toArray(Rule[]::new));
            }
            case BandlandsRule b -> new Bands(context.system);
            default -> new Game(rule.compile(context));
        };
    }

    /** One flat list; nothing behind a rule that always gives a block. */
    private void add(SequenceRule sequence, List<Rule> all) {
        for (MaterialRule m : sequence.sequence()) {
            while (m instanceof MaterialRule.HolderHolder h) m = h.holder().value();
            if (m instanceof SequenceRule s) add(s, all);
            else {
                Rule r = rule(m);
                if (r != null) all.add(r);
            }
            if (!all.isEmpty() && all.getLast() instanceof Fixed) return;
        }
    }

    private static final class Fixed extends Rule {
        private final BlockState state;

        Fixed(BlockState state) {
            this.state = state;
        }

        @Override
        BlockState at(Rules r) {
            return state;
        }
    }

    private static final class If extends Rule {
        private final Test test;
        private final Rule then;

        If(Test test, Rule then) {
            this.test = test;
            this.then = then;
        }

        @Override
        BlockState at(Rules r) {
            return test.at(r) ? then.at(r) : null;
        }
    }

    private static final class First extends Rule {
        private final Rule[] rules;

        First(Rule[] rules) {
            this.rules = rules;
        }

        @Override
        BlockState at(Rules r) {
            for (Rule rule : rules) {
                BlockState s = rule.at(r);
                if (s != null) return s;
            }
            return null;
        }
    }

    /** The coloured layers of badlands: the noise that shifts them is read once per column. */
    private static final class Bands extends Rule {
        private final Noise shift;
        private final BlockState[] bands;
        /** How many layers below each one look the same. */
        private final int[] same;
        private int column = -1, offset;

        Bands(MaterialSystem system) {
            shift = system.clayBandsOffsetNoise;
            bands = system.clayBands;
            int n = bands.length;
            same = new int[n];
            for (int i = 0; i < n; i++) while (same[i] < n && bands[(i - same[i] - 1 + 2 * n) % n] == bands[i]) same[i]++;
        }

        @Override
        BlockState at(Rules r) {
            if (column != r.column) {
                column = r.column;
                offset = Math.round(shift.get(r.x, 0.0, r.z) * 4.0F);
            }
            int i = (r.y + offset + bands.length) % bands.length;
            r.until(r.y - same[i]);
            return bands[i];
        }
    }

    /** A rule of the game this class does not know. */
    private static final class Game extends Rule {
        private final RuleEvaluator rule;

        Game(RuleEvaluator rule) {
            this.rule = rule;
        }

        @Override
        BlockState at(Rules r) {
            r.until(r.y);
            return rule.tryApply(r.x, r.y, r.z);
        }
    }

    // ---- conditions

    abstract static class Test {
        abstract boolean at(Rules r);
    }

    private Test test(MaterialCondition condition) {
        return switch (condition) {
            case MaterialCondition.HolderHolder h -> test(h.holder().value());
            case NotCondition n -> {
                Test t = test(n.target());
                yield t == Always.YES ? Always.NO : t == Always.NO ? Always.YES : new Not(t);
            }
            case BiomeCondition b -> {
                Set<Holder<Biome>> possible = context.possibleBiomes();
                if (possible != null) {
                    int in = 0;
                    for (Holder<Biome> h : possible) if (b.biomes().contains(h)) in++;
                    if (in == 0) yield Always.NO;
                    if (in == possible.size()) yield Always.YES;
                }
                yield new InBiome(b);
            }
            case StoneDepthCondition s -> new Depth(s);
            case WaterCondition w -> new Water(w);
            case YCondition c -> new Height(context.resolveAnchorY(c.anchor()), c.surfaceDepthMultiplier(), c.addStoneDepth());
            case VerticalGradientCondition g -> new Gradient(context.resolveAnchorY(g.trueAtAndBelow()), context.resolveAnchorY(g.falseAtAndAbove()), context.getOrCreateRandomFactory(g.randomName()));
            case NoiseThresholdCondition n when !n.is3d() -> new Between(noises.computeIfAbsent(n.noise(), k -> new FlatNoise(context.randomState.getOrCreateNoise(k))), n.minThreshold(), n.maxThreshold());
            case AbovePreliminarySurfaceCondition a -> new AboveSurface();
            case SteepCondition s -> new Steep();
            case HoleCondition h -> new Hole();
            case TemperatureCondition t -> new Cold();
            default -> new GameTest(condition.compile(context));
        };
    }

    private static final class Always extends Test {
        static final Always YES = new Always(), NO = new Always();

        @Override
        boolean at(Rules r) {
            return this == YES;
        }
    }

    private static final class Not extends Test {
        private final Test test;

        Not(Test test) {
            this.test = test;
        }

        @Override
        boolean at(Rules r) {
            return !test.at(r);
        }
    }

    private static final class InBiome extends Test {
        private final BiomeCondition condition;
        private Holder<Biome> last;
        private boolean was;

        InBiome(BiomeCondition condition) {
            this.condition = condition;
        }

        @Override
        boolean at(Rules r) {
            Holder<Biome> b = r.biome();
            if (b != last) {
                last = b;
                was = condition.biomes().contains(b);
            }
            return was;
        }
    }

    private static final class Depth extends Test {
        private final boolean ceiling, addSurface;
        private final int offset, range;
        private int column = -1, limit;

        Depth(StoneDepthCondition s) {
            ceiling = s.surfaceType() == CaveSurface.CEILING;
            addSurface = s.addSurfaceDepth();
            offset = s.offset();
            range = s.secondaryDepthRange();
        }

        @Override
        boolean at(Rules r) {
            if (column != r.column) {
                column = r.column;
                limit = 1 + offset + (addSurface ? r.surfaceDepth : 0) + (range == 0 ? 0 : (int) Mth.map(r.context.getSurfaceSecondary(), -1.0, 1.0, 0.0, range));
            }
            if (ceiling) {
                if (r.below <= limit) return true;
                r.until(r.y - (r.below - limit) + 1);
                return false;
            }
            if (r.above > limit) return false;
            r.until(r.y - (limit - r.above));
            return true;
        }
    }

    private static final class Water extends Test {
        private final int offset, perDepth;
        private final boolean addDepth;

        Water(WaterCondition w) {
            offset = w.offset();
            perDepth = w.surfaceDepthMultiplier();
            addDepth = w.addStoneDepth();
        }

        @Override
        boolean at(Rules r) {
            if (r.water == Integer.MIN_VALUE) return true;
            int least = r.water + offset + r.surfaceDepth * perDepth;
            if (addDepth) return r.y + r.above >= least; // the sum stays the same on the way down
            if (r.y < least) return false;
            r.until(least);
            return true;
        }
    }

    private static final class Height extends Test {
        private final int anchor, perDepth;
        private final boolean addDepth;

        Height(int anchor, int perDepth, boolean addDepth) {
            this.anchor = anchor;
            this.perDepth = perDepth;
            this.addDepth = addDepth;
        }

        @Override
        boolean at(Rules r) {
            int least = anchor + r.surfaceDepth * perDepth;
            if (addDepth) return r.y + r.above >= least;
            if (r.y < least) return false;
            r.until(least);
            return true;
        }
    }

    private static final class Gradient extends Test {
        private final int yes, no;
        private final PositionalRandomFactory random;
        private final boolean plain;
        private final long low, high;

        Gradient(int yes, int no, PositionalRandomFactory random) {
            this.yes = yes;
            this.no = no;
            this.random = random;
            plain = random.getClass() == XoroshiroRandomSource.XoroshiroPositionalRandomFactory.class;
            low = plain ? ((XoroshiroRandomSource.XoroshiroPositionalRandomFactory) random).seedLo : 0;
            high = plain ? ((XoroshiroRandomSource.XoroshiroPositionalRandomFactory) random).seedHi : 0;
        }

        @Override
        boolean at(Rules r) {
            if (r.y <= yes) return true;
            if (r.y >= no) {
                r.until(Math.max(no, yes + 1));
                return false;
            }
            r.until(r.y);
            double chance = Mth.map(r.y, yes, no, 1.0, 0.0);
            return (plain ? this.first(r.x, r.y, r.z) : random.at(r.x, r.y, r.z).nextFloat()) < chance;
        }

        /** The first number of the random source the game would make for this block (three objects), worked out in place. */
        private float first(int x, int y, int z) {
            long a = Mth.getSeed(x, y, z) ^ low, b = high;
            if ((a | b) == 0) {
                a = RandomSupport.GOLDEN_RATIO_64;
                b = RandomSupport.SILVER_RATIO_64;
            }
            return (float) (Long.rotateLeft(a + b, 17) + a >>> 40) * 5.9604645E-8F;
        }
    }

    private static final class AboveSurface extends Test {
        @Override
        boolean at(Rules r) {
            int least = r.context.getMinSurfaceLevel();
            if (r.y < least) return false;
            r.until(least);
            return true;
        }
    }

    /** A noise of the column, read once for all conditions that ask for it. */
    private static final class FlatNoise {
        private final Noise noise;
        private int column = -1;
        private double value;

        FlatNoise(Noise noise) {
            this.noise = noise;
        }

        double at(Rules r) {
            if (column != r.column) {
                column = r.column;
                value = noise.get(r.x, 0.0, r.z);
            }
            return value;
        }
    }

    private static final class Between extends Test {
        private final FlatNoise noise;
        private final double min, max;

        Between(FlatNoise noise, double min, double max) {
            this.noise = noise;
            this.min = min;
            this.max = max;
        }

        @Override
        boolean at(Rules r) {
            double v = noise.at(r);
            return v >= min && v <= max;
        }
    }

    private static final class Steep extends Test {
        @Override
        boolean at(Rules r) {
            return r.context.surfaceGradientX() <= -4 || r.context.surfaceGradientZ() >= 4;
        }
    }

    private static final class Hole extends Test {
        @Override
        boolean at(Rules r) {
            return r.surfaceDepth <= 0;
        }
    }

    private static final class Cold extends Test {
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        @Override
        boolean at(Rules r) {
            Holder<Biome> b = r.biome();
            r.until(r.y);
            return b.value().coldEnoughToSnow(pos.set(r.x, r.y, r.z), r.context.getSeaLevel());
        }
    }

    private static final class GameTest extends Test {
        private final ConditionEvaluator test;

        GameTest(ConditionEvaluator test) {
            this.test = test;
        }

        @Override
        boolean at(Rules r) {
            r.until(r.y);
            return test.test();
        }
    }
}
