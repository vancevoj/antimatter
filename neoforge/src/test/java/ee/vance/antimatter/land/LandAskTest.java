package ee.vance.antimatter.land;

import com.mojang.serialization.MapCodec;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorPreset;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorPresets;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every generator the game can make a world with is asked for its land, without a game. */
class LandAskTest {
    private static HolderLookup.Provider all;

    @BeforeAll
    static void start() {
        SharedConstants.tryDetectVersion();
        // NeoForge asks its list of mods while the game starts: there are none.
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), java.util.Map.of());
        Bootstrap.bootStrap();
        all = VanillaRegistries.createLookup();
    }

    /** What the game's own column says: the first block above the ground, and above the water on it or the lowest block. */
    private static int[] own(ChunkGenerator g, LevelHeightAccessor level, RandomState r, int x, int z) {
        int low = level.getMinBuildHeight(), solid = g.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, r), any = g.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, r);
        // A layer of snow is no obstacle to the game, but what one sees.
        if (g instanceof FlatLevelSource f && f.settings().getLayers().getLast() != null && f.settings().getLayers().getLast().is(net.minecraft.world.level.block.Blocks.SNOW)) solid = any;
        return new int[]{solid <= low ? LandGround.NONE : solid, any > solid ? any : low};
    }

    private static RandomState random(ChunkGenerator g, LevelHeightAccessor level) {
        return RandomState.create(g instanceof NoiseBasedChunkGenerator n ? n.generatorSettings().value() : NoiseGeneratorSettings.dummy(), all.lookupOrThrow(Registries.NOISE), 20261229L);
    }

    @Test
    void flatWorldsAsTheirLayersSay() {
        int[] seen = {0};
        for (int low : new int[]{-64, 0, -128}) {
            LevelHeightAccessor level = LevelHeightAccessor.create(low, 384 - low);
            all.lookupOrThrow(Registries.FLAT_LEVEL_GENERATOR_PRESET).listElements().forEach(p -> {
                FlatLevelSource g = made(p.value());
                RandomState r = random(g, level);
                LandAsk a = new LandAsk(g, level, r);
                int[] own = own(g, level, r, 5, -9);
                assertEquals(own[0], a.height(5, -9, LandGround.NONE), p.key() + " from " + low);
                assertEquals(own[1], a.sea(), p.key() + " from " + low);
                a.climate(5, a.sea(), -9);
                seen[0]++;
            });
        }
        assertTrue(seen[0] >= 27, "presets: " + seen[0]);
    }

    @Test
    void theUsualFlatWorldTheVoidAndTheWaterWorld() {
        LevelHeightAccessor level = LevelHeightAccessor.create(-64, 384);
        LandAsk flat = flat(FlatLevelGeneratorPresets.CLASSIC_FLAT, level), none = flat(FlatLevelGeneratorPresets.THE_VOID, level), water = flat(FlatLevelGeneratorPresets.WATER_WORLD, level);
        assertEquals(-60, flat.height(1000, 1000, LandGround.NONE));
        assertTrue(flat.sea() < -60, "no water on it");
        assertEquals(LandGround.NONE, none.height(0, 0, LandGround.NONE));
        assertEquals(90, water.sea() - water.height(0, 0, LandGround.NONE));
    }

    private static LandAsk flat(ResourceKey<FlatLevelGeneratorPreset> key, LevelHeightAccessor level) {
        FlatLevelSource g = made(all.lookupOrThrow(Registries.FLAT_LEVEL_GENERATOR_PRESET).getOrThrow(key).value());
        return new LandAsk(g, level, random(g, level));
    }

    /** The game reads its presets from files, which counts their layers out; here that has to be asked for. */
    private static FlatLevelSource made(FlatLevelGeneratorPreset p) {
        p.settings().updateLayers();
        return new FlatLevelSource(p.settings());
    }

    /** Overworld as usual, with large biomes, amplified, of one biome and flat, with its Nether and its End: neither way of asking fails, and both tell the game's heights. */
    @Test
    void worldsOfEveryPreset() {
        all.lookupOrThrow(Registries.WORLD_PRESET).listElements().filter(p -> p.key() != WorldPresets.DEBUG).forEach(p -> {
            WorldDimensions w = p.value().createWorldDimensions();
            for (var stem : List.of(LevelStem.OVERWORLD, LevelStem.NETHER, LevelStem.END)) {
                LevelStem s = w.get(stem).orElseThrow();
                int low = s.type().value().minY(), high = s.type().value().height();
                check(p.key().location().getPath() + " " + stem.location().getPath(), s.generator(), LevelHeightAccessor.create(low, high), s.type().value().hasCeiling());
            }
        });
    }

    /** The two kinds of land only data packs use: caves under a ceiling and islands in the sky. The formulas miss some of the small islands' thin rims there. */
    @Test
    void islandsAndCaves() {
        var biome = new FixedBiomeSource(all.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS));
        for (var key : List.of(NoiseGeneratorSettings.FLOATING_ISLANDS, NoiseGeneratorSettings.CAVES)) {
            var g = new NoiseBasedChunkGenerator(biome, all.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(key));
            check(key.location().getPath(), g, LevelHeightAccessor.create(-64, 384), true);
        }
    }

    /** A list of biomes the game does not have gets the sampler of the world: Fabric API's End finds the seed there, and only there. */
    @Test
    void otherBiomeSourcesGetTheWorldsOwnSampler() {
        Holder<Biome> plains = all.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS);
        Climate.Sampler[] seen = {null};
        var source = new BiomeSource() {
            @Override
            protected MapCodec<? extends BiomeSource> codec() {
                throw new UnsupportedOperationException();
            }

            @Override
            protected Stream<Holder<Biome>> collectPossibleBiomes() {
                return Stream.of(plains);
            }

            @Override
            public Holder<Biome> getNoiseBiome(int x, int y, int z, Climate.Sampler sampler) {
                seen[0] = sampler;
                return plains;
            }
        };
        var g = new NoiseBasedChunkGenerator(source, all.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.END));
        RandomState r = random(g, LevelHeightAccessor.create(0, 256));
        new LandNoise(g, r).climate(4000, 60, 4000);
        assertSame(r.sampler(), seen[0]);
    }

    private static void check(String name, ChunkGenerator g, LevelHeightAccessor level, boolean special) {
        RandomState r = random(g, level);
        LandAsk ask = new LandAsk(g, level, r);
        LandGround noise = g instanceof NoiseBasedChunkGenerator n ? new LandNoise(n, r) : ask;
        int off = 0, places = 0;
        for (int i = 0; i < 40; i++) {
            int x = (i * 7919 % 4001 - 2000) * 4, z = (i * 104729 % 4001 - 2000) * 4, own = own(g, level, r, x, z)[0], a = ask.height(x, z, LandGround.NONE), b = noise.height(x, z, LandGround.NONE);
            assertEquals(own, a, name + " at " + x + " " + z);
            ask.climate(x, a == LandGround.NONE ? ask.sea() : a, z);
            int y = a == LandGround.NONE ? noise.sea() : a;
            assertEquals(LandWorld.name(g.getBiomeSource().getNoiseBiome(x >> 2, y >> 2, z >> 2, r.sampler())), noise.climate(x, y, z).look(), name + ", the biome at " + x + " " + z);
            noise.rough(x, z, LandGround.NONE);
            places++;
            if (own != b && (own == LandGround.NONE || b == LandGround.NONE || Math.abs(own - b) > 6)) off++;
        }
        if (!special) assertTrue(off <= places / 10, name + ": the formulas are off at " + off + " of " + places);
    }
}
