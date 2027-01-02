package rip.antimatter.land;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the game's rules lay on the ground gets into the columns of computed land ({@link LandGround.Cover}). */
class LandCoveredTest {
    private static final int SEA = 63;

    /** Flat ground at a height, with the same thing on top everywhere. */
    private static long column(int ground, boolean cold, int on, int raised) {
        LandSeed seed = new LandSeed(() -> new LandGround() {
            @Override
            public int height(int x, int z, int near) {
                return ground;
            }

            @Override
            public Climate climate(int x, int y, int z) {
                return new Climate("mod:nowhere", 0x123456, 0x3F76E4, cold, cold);
            }

            @Override
            public Solid solid() {
                return new Solid((x, y, z) -> (ground - y) / 64., 4, 8, -64, 320);
            }

            @Override
            public Cover cover() {
                return new Cover() {
                    @Override
                    public void begin(LandTree.Around top) {
                        assertEquals(ground, top.at(5, 5));
                    }

                    @Override
                    public Climate climate(int x, int y, int z) {
                        assertTrue(y >= SEA);
                        return new Climate("mod:nowhere", 0x123456, 0x3F76E4, cold, cold);
                    }

                    @Override
                    public int raise(int x, int z, int y) {
                        return Math.max(raised, y);
                    }

                    @Override
                    public int at(int x, int y, int z, int thick, boolean berg) {
                        assertEquals(Math.max(raised, ground), y);
                        assertEquals(raised > ground && ground < SEA, berg);
                        return on;
                    }
                };
            }

            @Override
            public int sea() {
                return SEA;
            }
        }, new LandLook(Path.of("does", "not", "exist"), false));
        return seed.make(LandKey.of(0, 0, 0), new long[LandKey.COLUMNS])[LandKey.SIZE * 7 + 9];
    }

    @Test
    void theBlockOnTopGivesTheColour() {
        long c = column(80, false, 0x828282, 0);
        assertEquals(0x828282, LandColumn.rgb(c));
        assertEquals(80, LandColumn.top(c));
        assertTrue(!LandColumn.grassy(c));
        assertTrue(LandColumn.grassy(column(80, false, 0x91BD59 | LandGround.Cover.GRASSY, 0)));
    }

    /** As it is where somebody has been: a layer counts as a block. Ice and powder snow have none on them. */
    @Test
    void aLayerOfSnow() {
        assertEquals(81, LandColumn.top(column(80, true, 0x866043 | LandGround.Cover.EARTH, 0)));
        long ice = column(80, true, 0x8DB4FA | LandGround.Cover.BARE, 0);
        assertEquals(80, LandColumn.top(ice));
        assertEquals(0x8DB4FA, LandColumn.rgb(ice));
        long powder = column(80, true, 0xF8FDFD | LandGround.Cover.SNOW | LandGround.Cover.BARE, 0);
        assertEquals(80, LandColumn.top(powder));
        assertTrue(LandColumn.drift(powder));
    }

    @Test
    void waterOnASwamp() {
        long c = column(63, false, 0x866043 | LandGround.Cover.WET, 0);
        assertEquals(LandColumn.WATER, LandColumn.kind(c));
        assertEquals(63, LandColumn.top(c));
        assertEquals(62, LandColumn.ground(c));
    }

    @Test
    void anIcebergStandsInTheSea() {
        long c = column(40, true, 0x8DB4FA | LandGround.Cover.BARE, 75);
        assertEquals(LandColumn.GROUND, LandColumn.kind(c));
        assertEquals(75, LandColumn.top(c));
        assertEquals(0x8DB4FA, LandColumn.rgb(c));
    }
}
