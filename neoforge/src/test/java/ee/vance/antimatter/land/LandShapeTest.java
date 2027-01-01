package ee.vance.antimatter.land;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The form of computed land against the blocks the game itself puts there. */
class LandShapeTest {
    private static HolderLookup.Provider all;

    @BeforeAll
    static void start() {
        SharedConstants.tryDetectVersion();
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), java.util.Map.of());
        Bootstrap.bootStrap();
        all = VanillaRegistries.createLookup();
    }

    private static LandShape shape(LandSeed.Density d, int x0, int z0, int blocks) {
        // No real formula is the same number everywhere, up to where there is only sky.
        LandShape s = new LandShape((x, y, z) -> y > 280 ? -1 : d.at(x, y, z) * (1 + Math.abs(x % 7) * 1e-9), 8, -64, 320);
        s.look(x0 - 8, z0 - 8, (blocks + 16) / 4 + 1, 4);
        return s;
    }

    private static String column(LandShape s, int x, int z) {
        int[] tops = new int[LandShape.MOST], unders = new int[LandShape.MOST];
        StringBuilder b = new StringBuilder();
        for (int i = 0, n = s.column(x, z, tops, unders); i < n; i++) b.append(i > 0 ? " " : "").append(tops[i]).append(unders[i] == LandGround.NONE ? "" : "-" + unders[i]);
        return b.toString();
    }

    @Test
    void flatLandIsItsHeight() {
        LandShape s = shape((x, y, z) -> (70.5 - y) / 64, 0, 0, 32);
        assertEquals("71", column(s, 3, 5));
        assertEquals("71", column(s, 31, 31));
        assertEquals("", column(shape((x, y, z) -> -1, 0, 0, 32), 3, 5));
    }

    /** A table: a plate 24 blocks wide on a leg of 8. Beside the leg there is the ground below the plate, in the leg there is none. */
    @Test
    void aPlateOnALegHasGroundBelowIt() {
        LandShape s = shape((x, y, z) -> {
            boolean plate = x >= 4 && x <= 28 && z >= 4 && z <= 28 && y >= 120 && y <= 136, leg = x >= 12 && x <= 20 && z >= 12 && z <= 20 && y <= 136;
            return plate || leg || y <= 64 ? 1 : -1;
        }, 0, 0, 32);
        assertEquals("140-117 68", column(s, 6, 6));
        assertEquals("140", column(s, 16, 16));
        assertEquals("68", column(s, 0, 0));
    }

    /** What no light comes into is not worth a wall: a cave is not there. */
    @Test
    void aCaveIsNotThere() {
        LandShape s = shape((x, y, z) -> y > 100 || y > 40 && y < 80 && x > 8 && x < 24 && z > 8 && z < 24 ? -1 : 1, 0, 0, 32);
        assertEquals("100", column(s, 16, 16));
    }

    /** An island that stands far above everything around is found, and so is the ground below it. */
    @Test
    void anIslandHighUpIsFound() {
        LandShape s = shape((x, y, z) -> y <= 64 || Math.hypot(x - 16, z - 16) < 13 && y >= 200 && y <= 216 ? 1 : -1, 0, 0, 32);
        assertEquals("220-197 68", column(s, 16, 16));
    }

    /** Solid blocks of the game that are air here, and the other way round, in share of all between the lowest and the highest surface around. */
    @Test
    void theGamesOwnTerrain() {
        for (var preset : List.of(WorldPresets.NORMAL, WorldPresets.AMPLIFIED)) {
            var g = (NoiseBasedChunkGenerator) all.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(preset).value().createWorldDimensions().get(LevelStem.OVERWORLD).orElseThrow().generator();
            RandomState r = RandomState.create(g.generatorSettings().value(), all.lookupOrThrow(Registries.NOISE), 4242);
            LevelHeightAccessor level = LevelHeightAccessor.create(-64, 384);
            LandGround.Solid solid = new LandNoise(g, r).solid();
            long wrong = 0, filled = 0, before = 0, blocks = 0, tops = 0, columns = 0;
            int[] top = new int[LandShape.MOST], under = new int[LandShape.MOST];
            for (int p = 0; p < 30; p++) {
                int x0 = (p * 7919 % 401 - 200) * 32, z0 = (p * 104729 % 401 - 200) * 32;
                LandShape s = new LandShape(solid.density(), solid.tall(), solid.low(), solid.high());
                s.look(x0 - 8, z0 - 8, 13, 4);
                NoiseColumn[] own = new NoiseColumn[64];
                int[] high = new int[64];
                int least = 320;
                for (int i = 0; i < 64; i++) {
                    own[i] = g.getBaseColumn(x0 + i % 8 * 4 + 1, z0 + i / 8 * 4 + 2, level, r);
                    int y = 319;
                    while (y > -64 && !own[i].getBlock(y).blocksMotion()) y--;
                    least = Math.min(least, high[i] = y + 1);
                }
                for (int i = 0; i < 64; i++) {
                    int n = s.column(x0 + i % 8 * 4 + 1, z0 + i / 8 * 4 + 2, top, under);
                    columns++;
                    if (Math.abs(top[0] - high[i]) <= 1) tops++;
                    for (int y = least; y < high[i]; y++) {
                        boolean is = own[i].getBlock(y).blocksMotion(), here = false;
                        for (int k = 0; k < n; k++) here |= y < top[k] && (under[k] == LandGround.NONE || y >= under[k]);
                        blocks++;
                        if (here && !is) filled++;
                        if (!here && is) wrong++;
                        if (!is) before++;
                    }
                }
            }
            System.out.printf("SHAPE %s: %.1f percent of the surfaces within a block; of all blocks above the lowest surface %.2f percent filled up (%.2f with one height for a column), %.2f percent missing%n",
                    preset.location().getPath(), 100. * tops / columns, 100. * filled / blocks, 100. * before / blocks, 100. * wrong / blocks);
            assertTrue(tops > columns * .9, preset + ": surfaces " + tops + " of " + columns);
            assertTrue(wrong < blocks * .02, preset + ": missing " + wrong + " of " + blocks);
        }
    }
}
