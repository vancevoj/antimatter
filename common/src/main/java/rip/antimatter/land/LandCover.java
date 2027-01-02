package rip.antimatter.land;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;
import net.minecraft.world.level.levelgen.synth.Noise;
import rip.antimatter.core.Log;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The block on top of the ground, from the rules the world itself lays its surface with (Minecraft 26.3): gravel on windy hills, podzol in old woods, the bands of the badlands, where snow
 * ends and stone begins. Nothing is generated, the rules are asked for single places. Every worker has its own.
 */
final class LandCover implements LandGround.Cover {
    /**
     * What is the same wherever a biome is.
     *
     * @param warmTo   below this height no snow lies, and from {@code coldFrom} on it always does
     * @param dry      the block that lies on top of it everywhere, or null: that depends on the place. {@code wet}: the same under water
     */
    private record Kind(LandGround.Climate warm, LandGround.Climate cold, int warmTo, int coldFrom, int raised, BlockState dry, BlockState wet) {
    }

    private static final int PILLARS = 1, BERGS = 2, KEPT = 1 << 10, ASKED = 256, THICK = 64;
    private static final BlockState STONE = Blocks.STONE.defaultBlockState(), DIRT = Blocks.DIRT.defaultBlockState();
    /** Asked for before the first piece, so that hardly anybody has to wait for a colour. */
    private static final List<Block> USUAL = List.of(Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.MUD, Blocks.STONE, Blocks.DEEPSLATE, Blocks.CALCITE, Blocks.GRAVEL, Blocks.SAND,
            Blocks.RED_SAND, Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.SNOW_BLOCK, Blocks.POWDER_SNOW, Blocks.PACKED_ICE, Blocks.ICE, Blocks.TERRACOTTA, Blocks.DYED_TERRACOTTA.white(), Blocks.DYED_TERRACOTTA.orange(),
            Blocks.DYED_TERRACOTTA.yellow(), Blocks.DYED_TERRACOTTA.brown(), Blocks.DYED_TERRACOTTA.red(), Blocks.DYED_TERRACOTTA.lightGray(), Blocks.END_STONE, Blocks.BEDROCK);

    private final LandWorld world;
    private final BiomeResolver source;
    private final BiomeManager biomes;
    private final Map<Biome, Kind> kinds = new IdentityHashMap<>();
    /** Biomes of four by four by four blocks: neighbours ask for the same ones. */
    private final long[] places = new long[KEPT];
    @SuppressWarnings("unchecked")
    private final Holder<Biome>[] found = new Holder[KEPT];
    /** Between these eight places the borders of biomes are drawn. Mostly there is none: the one biome of all eight, or null. */
    private final long[] cells = new long[KEPT];
    @SuppressWarnings("unchecked")
    private final Holder<Biome>[] alone = new Holder[KEPT];
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final Noise pillars, pillarRoofs, badlands, bergs, bergRoofs, ice;
    private final int sea;
    /** The biomes of the game's list change downwards, in caves, and not upwards. So there a place some blocks higher gives the same answer, and it is asked for only once. */
    private final int up;
    private final MaterialRuleContext place;
    private final RuleEvaluator rule;
    private LandTree.Around top;
    private Holder<Biome> here;

    private LandCover(LandWorld world, ServerLevel level, NoiseBasedChunkGenerator generator, RandomState random, BiomeResolver source, SamplerContext memory) {
        this.world = world;
        this.source = source;
        sea = generator.getSeaLevel();
        up = generator.getBiomeSource() instanceof MultiNoiseBiomeSource ? 7 : 0;
        biomes = new BiomeManager(this::quart, BiomeManager.obfuscateSeed(level.getSeed()));
        Arrays.fill(places, Long.MIN_VALUE);
        Arrays.fill(cells, Long.MIN_VALUE);
        pillars = random.getOrCreateNoise(Noises.BADLANDS_PILLAR);
        pillarRoofs = random.getOrCreateNoise(Noises.BADLANDS_PILLAR_ROOF);
        badlands = random.getOrCreateNoise(Noises.BADLANDS_SURFACE);
        bergs = random.getOrCreateNoise(Noises.ICEBERG_PILLAR);
        bergRoofs = random.getOrCreateNoise(Noises.ICEBERG_PILLAR_ROOF);
        ice = random.getOrCreateNoise(Noises.ICEBERG_SURFACE);
        top = (a, b) -> sea;
        here = quart(0, sea >> 2, 0);
        // One block far away from all land: nothing is worked out ahead for it.
        place = new MaterialRuleContext(random.surfaceSystem(), random, new DensityVolume(1, 1, 1, 30_000_000, 0, 30_000_000), random.samplersWithContext(memory), p -> here, new WorldGenerationContext(generator, level), null);
        rule = generator.generatorSettings().value().materialRule().value().compile(place);
        for (Block b : USUAL) world.paint(b.defaultBlockState());
    }

    private Holder<Biome> quart(int qx, int qy, int qz) {
        qy |= up;
        long at = BlockPos.asLong(qx, qy, qz);
        int i = (qx & 15) | (qz & 15) << 4 | (up == 0 ? qy : qy >> 3) << 8 & 0x300;
        if (places[i] == at) return found[i];
        places[i] = at;
        return found[i] = source.getNoiseBiome(qx, qy, qz);
    }

    /** The same as BiomeManager.getBiome. */
    private Holder<Biome> biome(int x, int y, int z) {
        int qx = x - 2 >> 2, qy = y - 2 >> 2, qz = z - 2 >> 2, i = (qx & 15) | (qz & 15) << 4 | (qy & 3) << 8;
        long at = BlockPos.asLong(qx, qy, qz);
        if (cells[i] != at) {
            Holder<Biome> one = quart(qx, qy, qz);
            for (int k = 1; k < 8 && one != null; k++) if (quart(qx + (k >> 1 & 1), qy + (k & 1), qz + (k >> 2)) != one) one = null; // upwards first: the formulas remember a column
            cells[i] = at;
            alone[i] = one;
        }
        return alone[i] != null ? alone[i] : biomes.getBiome(x, y, z);
    }

    @Override
    public void begin(LandTree.Around top) {
        this.top = top;
    }

    @Override
    public LandGround.Climate climate(int x, int y, int z) {
        here = biome(x, y, z);
        Biome b = here.value();
        Kind k = kinds.get(b);
        if (k == null) kinds.put(b, k = kind(here, x, z));
        return y >= k.warmTo && (y >= k.coldFrom || b.coldEnoughToSnow(pos.set(x, y, z), sea)) ? k.cold : k.warm;
    }

    private Kind kind(Holder<Biome> h, int x, int z) {
        Biome b = h.value();
        String name = LandWorld.name(h);
        int guess = LandPaint.guess(name, b.getBaseTemperature(), b.getGrassColor(x, z));
        int raised = h.is(Biomes.ERODED_BADLANDS) ? PILLARS : h.is(Biomes.FROZEN_OCEAN) || h.is(Biomes.DEEP_FROZEN_OCEAN) ? BERGS : 0, warmTo = Integer.MIN_VALUE, coldFrom = Integer.MAX_VALUE;
        // It gets colder by .00125 with every block from 17 above the sea on, give or take 8 blocks: only around the line between rain and snow every place has to be asked. Frozen seas have warm spots.
        if (!b.hasPrecipitation()) warmTo = Integer.MAX_VALUE;
        else if (raised != BERGS) {
            double line = sea + 17 + (b.getBaseTemperature() - .15) * 800;
            if (b.getBaseTemperature() < .15f) coldFrom = Integer.MIN_VALUE;
            else {
                warmTo = (int) Math.max(sea + 17, line - 10);
                coldFrom = (int) Math.max(sea + 18, line + 10);
            }
        }
        return new Kind(new LandGround.Climate(name, guess, b.getWaterColor(), false, false), new LandGround.Climate(name, guess, b.getWaterColor(), true, true), warmTo, coldFrom, raised, same(false), same(true));
    }

    /** Plains are grass and deserts sand: where hardly one place in a hundred has another block, no place is asked. That is so for most of the land. */
    private BlockState same(boolean wet) {
        LandTree.Around before = top;
        top = (a, b) -> sea + 8;
        BlockState first = null;
        int other = 0;
        for (int i = 0; i < ASKED && other <= ASKED / 100 + 1; i++) {
            BlockState s = ask(i * 7919 % 4001 * 3 - 6000, wet ? sea - 1 - i % 24 : sea + (i % 3 == 0 ? i % 4 : i * 37 % 140), i * 104729 % 4001 * 3 - 6000, THICK);
            if (first == null) first = s;
            else if (s != first) other++;
        }
        top = before;
        return other <= ASKED / 100 + 1 ? first : null;
    }

    /** What the rules lay there in the biome that is {@link #here}. */
    private BlockState ask(int x, int y, int z, int thick) {
        int i = x & 15, j = z & 15, ox = x - i, oz = z - j;
        place.updateXZ(x, z, height(ox + Math.min(i + 1, 15), z) - height(ox + Math.max(i - 1, 0), z), height(x, oz + Math.min(j + 1, 15)) - height(x, oz + Math.max(j - 1, 0)));
        // The rough surface below which no grass grows: what is asked for here always lies above it.
        place.lastMinSurfaceLevelUpdate = place.lastUpdateXZ;
        place.minSurfaceLevel = Integer.MIN_VALUE;
        place.updateY(1, thick, y < sea ? sea : Integer.MIN_VALUE, y - 1);
        BlockState s = rule.tryApply(x, y - 1, z);
        return s == null ? STONE : s;
    }

    private int height(int x, int z) {
        return Math.max(sea, top.at(x, z));
    }

    /** As SurfaceExtensions does it. */
    @Override
    public int raise(int x, int z, int y) {
        int raised = kinds.get(here.value()).raised;
        if (raised == PILLARS && y >= sea) {
            double d = Math.min(Math.abs(badlands.get(x, 0, z) * 8.25), pillars.get(x * .2, 0, z * .2) * 15);
            if (d > 0) return Math.max(y, (int) Math.floor(64 + Math.min(d * d * 2.5, Math.ceil(Math.abs(pillarRoofs.get(x * .75, 0, z * .75) * 1.5) * 50) + 24)) + 1);
        } else if (raised == BERGS && y < sea) {
            double d = Math.min(Math.abs(ice.get(x, 0, z) * 8.25), bergs.get(x * 1.28, 0, z * 1.28) * 15);
            if (d <= 1.8) return y;
            double tall = Math.min(d * d * 1.2, Math.ceil(Math.abs(bergRoofs.get(x * 1.17, 0, z * 1.17) * 1.5) * 40) + 14);
            if (here.value().shouldMeltFrozenOceanIcebergSlightly(pos.set(x, sea, z), sea)) tall -= 2;
            if (tall > 2) return Math.max(y, (int) (sea + tall));
        }
        return y;
    }

    @Override
    public int at(int x, int y, int z, int thick, boolean berg) {
        Kind k = kinds.get(here.value());
        BlockState s = y < sea ? k.wet : k.dry;
        // So high its top is snow. Lower ones are ice, here and there a little of both.
        if (berg) s = (y > sea + 23 ? Blocks.SNOW_BLOCK : Blocks.PACKED_ICE).defaultBlockState();
        else if (s == null) s = ask(x, y, z, thick);
        boolean wet = y >= sea && !s.getFluidState().isEmpty();
        if (wet) s = DIRT;
        LandWorld.Paint p = world.paint(s);
        for (int i = 0; p == null && i < 50; i++) { // the thread that draws finds it out in its next frame
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            p = world.paint(s);
        }
        if (p == null || p.kind() != LandWorld.Paint.SOLID) return UNKNOWN;
        boolean snow = s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW);
        return p.colour(here.value(), x, z) & 0xFFFFFF | (p.grassy() ? GRASSY : 0) | (snow ? SNOW : 0) | (wet ? WET : 0) | (s.is(BlockTags.CANNOT_SUPPORT_SNOW_LAYER) || s.is(Blocks.POWDER_SNOW) ? BARE : 0) | (berg ? DEEP : 0)
                | (s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT) || s.is(Blocks.PODZOL) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.MYCELIUM) ? EARTH : 0);
    }

    /** Null: this world's rules want something that only a real chunk has. The land then has the mean colours of its biomes. */
    static LandCover of(LandWorld world, ServerLevel level, NoiseBasedChunkGenerator generator, RandomState random, BiomeResolver source, SamplerContext memory) {
        try {
            LandCover c = new LandCover(world, level, generator, random, source, memory);
            c.climate(8, c.sea, 8);
            c.ask(8, c.sea, 8, 8);
            return c;
        } catch (RuntimeException | LinkageError e) {
            Log.warn("Distant land: the rules of this world's surface cannot be asked for single places (" + e + ")");
            return null;
        }
    }
}
