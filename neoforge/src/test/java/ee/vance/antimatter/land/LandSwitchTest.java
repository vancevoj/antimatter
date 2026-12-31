package ee.vance.antimatter.land;

import ee.vance.antimatter.api.LandBridge;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** A shader pack is switched on or off: what is known about the land stays, and only what is drawn in another form is made anew. */
class LandSwitchTest {
    /** Takes the land's meshes as a shader pack does, and counts them. */
    private static final class Pack implements LandBridge.Painter {
        int uploads, open;

        @Override
        public boolean meshes() {
            return true;
        }

        @Override
        public boolean joined() {
            return false;
        }

        @Override
        public boolean skyLow() {
            return true;
        }

        @Override
        public LandBridge.Mesh mesh() {
            open++;
            return new LandBridge.Mesh() {
                @Override
                public void upload(ByteBuffer corners, int count) {
                    uploads++;
                }

                @Override
                public void close() {
                    open--;
                }
            };
        }
    }

    private final AtomicInteger computed = new AtomicInteger();
    private final LandStore.Maker hills = (key, columns) -> {
        computed.incrementAndGet();
        int cell = 1 << LandKey.level(key), x0 = LandKey.x(key) * 32, z0 = LandKey.z(key) * 32;
        for (int i = 0; i < columns.length; i++) {
            if (columns[i] != 0) continue;
            int top = 70 + (int) (12 * Math.sin((x0 + i % 32) * cell / 90.) * Math.cos((z0 + i / 32) * cell / 70.));
            columns[i] = LandColumn.of(LandKind.GRASS, top, top, 0x5A8A3C, 0, true);
        }
    };
    private final LandMesher mesher = new LandMesher();
    private final LandStore store = new LandStore(new LandFiles(null, true), 6144);
    private final Pack one = new Pack(), other = new Pack();
    private long time = System.nanoTime();

    /** Frames and workers until nothing is missing; how many pieces that took. */
    private int finish(Land l) {
        int made = 0;
        for (int round = 0; round < 50; round++) {
            time += 1_000_000_000L;
            l.look(time, 100, 90, 100, 1, 0, 400, 192);
            l.choose();
            int before = made;
            while (l.piece(mesher)) {
                made++;
                l.place(System.nanoTime(), 1_000_000_000L);
            }
            if (made == before) return made;
        }
        return fail("never complete");
    }

    @Test
    void columnsStayAndSwitchingBackCostsNothing() {
        LandHome home = new LandHome(store, hills, one, true);
        Land first = home.land();
        int pieces = finish(first), columns = computed.get(), uploads = one.uploads;
        assertTrue(pieces > 100 && columns >= pieces, pieces + " pieces, " + columns + " computed");
        Land second = home.show(other);
        assertNotSame(first, second);
        assertEquals(pieces, finish(second));
        assertEquals(columns, computed.get(), "nothing is computed a second time");
        assertEquals(uploads, other.uploads);
        assertSame(first, home.show(one));
        assertEquals(0, finish(first));
        assertEquals(uploads, one.uploads);
        assertSame(second, home.show(other));
        assertEquals(0, finish(second));
        assertEquals(columns, computed.get());
    }

    /** The new picture is begun before its first frame: with a pack that one takes seconds. */
    @Test
    void theNewPictureDoesNotWaitForItsFirstFrame() {
        LandHome home = new LandHome(store, hills, one, true);
        finish(home.land());
        Land second = home.show(other);
        assertTrue(second.choose());
        assertTrue(second.piece(mesher));
        assertTrue(second.workers > 1);
    }

    @Test
    void whatChangesMeanwhileIsMadeAgainOnTheWayBack() {
        LandHome home = new LandHome(store, hills, one, true);
        Land first = home.land();
        finish(first);
        finish(home.show(other));
        int level = 0;
        while (!first.has(LandKey.of(level, 400 >> 5 + level, 100 >> 5 + level))) level++;
        long key = LandKey.of(level, 400 >> 5 + level, 100 >> 5 + level);
        home.changed(key);
        assertEquals(1, finish(home.land()), "in the picture that is shown");
        assertSame(first, home.show(one));
        assertEquals(1, finish(first), "and in the one that waited");
    }

    @Test
    void whereTwoDoNotFitOnlyThePiecesGo() {
        LandHome home = new LandHome(store, hills, one, false);
        finish(home.land());
        int columns = computed.get();
        assertTrue(one.open > 0);
        home.show(other);
        Land.clear();
        assertEquals(0, one.open);
        finish(home.land());
        assertEquals(columns, computed.get());
    }

    @Test
    void piecesDoNotWaitForEver() {
        LandHome home = new LandHome(store, hills, one, true);
        finish(home.land());
        home.show(other);
        home.forget(System.nanoTime() + 60_000_000_000L);
        Land.clear();
        assertTrue(one.open > 0, "after a minute");
        home.forget(System.nanoTime() + 600_000_000_000L);
        Land.clear();
        assertEquals(0, one.open, "after ten");
    }
}
