package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Computers made up of numbers play for half an hour: they reach the refresh rate, come to rest and do not swing. */
class ReachTest {
    private static final long GB = 1L << 30;

    private record Computer(String name, DeviceTable row, long pixels, int hz, double cpu, double gpu, boolean modern, boolean pack) {
        Ladder ladder(boolean land) {
            return new Ladder(row, modern, pack, land, 4 * GB);
        }

        double time() {
            return 1000. / hz;
        }
    }

    /** Real prices are not the ones of the ladder: up to a third more or less. */
    private static final class World {
        final Computer c;
        final Ladder l;
        final Reach reach;
        final Random random = new Random(7);
        final double wrong;
        int changes, late, lastChange, seconds;
        double heavier = 1;

        World(Computer c, double wrong) {
            this.c = c;
            this.wrong = wrong;
            l = c.ladder(false);
            reach = new Reach(l, l.first(Ladder.guess(c.row.tier(), c.pixels, c.pack), Reach.FULL * c.time()));
        }

        double work(int side) {
            double price = l.work(reach.at(), side);
            return (side == 0 ? c.cpu : c.gpu) * heavier * (1 + (price - 1) * wrong) * (.96 + .08 * random.nextDouble());
        }

        void play(int secondsLong) {
            for (int i = 0; i < secondsLong; i++) {
                seconds++;
                double cpu = work(0), gpu = work(1);
                if (Math.max(cpu, gpu) > c.time()) late++;
                if (reach.second(cpu, gpu, c.time(), 0, false)) {
                    changes++;
                    lastChange = seconds;
                }
            }
        }

        double load() {
            return Math.max(work(0), work(1)) / c.time();
        }
    }

    private static Computer[] computers() {
        return new Computer[]{
                new Computer("integrated at 60 Hz", DeviceTable.IGPU_MID_TABLE, 1920 * 1200, 60, 2.2, 3.4, true, false),
                new Computer("weak integrated at 60 Hz", DeviceTable.IGPU_LOW_TABLE, 1920 * 1080, 60, 4, 9, false, false),
                new Computer("middle card at 60 Hz", DeviceTable.DISCRETE_TABLE, 1920 * 1080, 60, 1.3, 1.2, true, false),
                new Computer("middle card at 165 Hz", DeviceTable.DISCRETE_TABLE, 2560 * 1440, 165, 1.4, 1.6, true, false),
                new Computer("strong card at 240 Hz", DeviceTable.DISCRETE_HIGH_TABLE, 2560 * 1440, 240, .8, .65, true, false),
                new Computer("strong card at 240 Hz, 4K", DeviceTable.DISCRETE_HIGH_TABLE, 3840 * 2160, 240, .8, 1.3, false, false),
                new Computer("middle card at 60 Hz with a pack", DeviceTable.DISCRETE_TABLE, 2560 * 1440, 60, 2, 9, true, true),
                new Computer("strong card at 240 Hz with a pack", DeviceTable.DISCRETE_HIGH_TABLE, 2560 * 1440, 240, 1.2, 5, false, true)};
    }

    @Test
    void everyComputerReachesItsRateAndComesToRest() {
        for (Computer c : computers()) for (double wrong : new double[]{.7, 1, 1.35}) {
            World w = new World(c, wrong);
            w.play(300);
            w.late = 0;
            int before = w.changes;
            w.play(1500);
            String what = c.name + ", prices times " + wrong + ": " + Arrays.toString(w.reach.at()) + ", load " + w.load();
            boolean floor = true;
            for (int i = 0; i < w.reach.at().length; i++) floor &= !w.l.knobs.get(i).live() || w.reach.at()[i] == 0;
            if (!floor || w.load() < 1) assertTrue(w.late <= 3, what + ", " + w.late + " late seconds");
            assertTrue(w.changes - before <= 4, what + ", " + (w.changes - before) + " changes after five minutes");
        }
    }

    @Test
    void theMenuUsesTheRoomThereIs() {
        Computer c = computers()[2];
        World w = new World(c, 1);
        w.play(60);
        int before = w.reach.at()[0];
        assertTrue(w.load() < Reach.FULL);
        w.reach.menu(c.time(), 0);
        w.play(60);
        assertTrue(w.reach.at()[0] >= before);
        assertTrue(w.load() < Reach.HIGH);
        assertFalse(w.reach.menu(c.time(), 0), "and then there is nothing left to do");
    }

    /** Every picture has its full size, so there is little that can go while somebody plays. All of that goes at once, and the next menu takes the rest. */
    @Test
    void aHeavierSceneIsAnsweredAtOnceAndByTheNextMenu() {
        for (Computer c : computers()) {
            World w = new World(c, 1);
            w.play(300);
            w.reach.menu(c.time(), 0);
            w.play(60);
            w.heavier = Math.max(1, 1.15 / w.load());
            w.play(25);
            int[] now = w.reach.at();
            if (w.reach.stuck()) for (int i = 0; i < now.length; i++) if (w.l.knobs.get(i).live()) assertEquals(0, now[i], c.name + ": " + w.l.knobs.get(i).key());
            w.reach.menu(c.time(), 0);
            w.late = 0;
            w.play(60);
            assertTrue(w.late <= 3 || Arrays.stream(w.reach.at()).allMatch(x -> x == 0), c.name + ": " + w.late + " late seconds, load " + w.load() + " " + Arrays.toString(w.reach.at()));
            w.heavier = 1;
            w.changes = 0;
            w.play(1200);
            assertTrue(w.changes <= 2 * now.length + 4, c.name + ": " + w.changes + " changes");
            assertTrue(w.load() < Reach.HIGH || Arrays.stream(w.reach.at()).allMatch(x -> x == 0), c.name);
        }
    }

    @Test
    void oneHardSecondLowersNothingInTheMenu() {
        for (Computer c : computers()) {
            World w = new World(c, 1);
            w.play(200);
            w.reach.menu(c.time(), 0);
            w.play(60);
            int[] before = w.reach.at();
            w.reach.second(1.1 * c.time(), 1.1 * c.time(), c.time(), 0, false);
            w.play(3);
            w.reach.menu(c.time(), 0);
            int[] after = w.reach.at();
            for (int i = 0; i < before.length; i++) assertTrue(after[i] >= before[i], c.name + ": " + w.l.knobs.get(i).key() + " went down");
        }
    }

    @Test
    void aWaitForTheScreenInsideTheFrameIsNoWork() {
        for (Computer c : computers()) {
            World w = new World(c, 1);
            w.play(200);
            int[] before = w.reach.at();
            // The driver stops every frame for two refreshes, the threads have little to do.
            for (int i = 0; i < 120; i++) assertFalse(w.reach.second(Reach.processor(.15 * c.time(), 2 * c.time()), .3 * c.time(), c.time(), .06, true), c.name);
            assertArrayEquals(before, w.reach.at(), c.name);
            assertFalse(w.reach.stuck(), c.name);
        }
        assertEquals(1.3, Reach.processor(1, 0), 1e-9);
        assertEquals(1.1, Reach.processor(1, 1.1), 1e-9, "a frame cannot have worked longer than it took");
    }

    @Test
    void landGivesWayOnlyWhenNothingElseCan() {
        for (Computer c : computers()) {
            World w = new World(c, 1);
            w.play(200);
            // A pack at 240 Hz in full size can be too much for a card at the lowest steps already.
            assertEquals(Math.max(c.cpu, c.gpu) * 1.04 > Reach.HIGH * c.time(), w.reach.stuck(), c.name);
            for (int i = 0; i < 60; i++) w.reach.second(3 * c.time(), 3 * c.time(), c.time(), .06, false);
            assertTrue(w.reach.stuck(), c.name + ": everything is down and it is still too much");
            for (int i = 0; i < 60; i++) w.reach.second(.5 * c.time(), .5 * c.time(), c.time(), .06, false);
            assertFalse(w.reach.stuck(), c.name);
        }
    }

    /** A Mac of 2012 (Intel HD Graphics 4000) got 18 chunks and mobs one and a half times as far on the first click, and drew 8 to 20 frames a second. */
    @Test
    void theWeakestGraphicsBeginAtTheBottom() {
        for (long pixels : new long[]{1366 * 768, 1920 * 1080, 2560 * 1440}) for (boolean modern : new boolean[]{true, false}) {
            Ladder l = new Ladder(DeviceTable.IGPU_LOW_TABLE, modern, false, false, 8 * GB);
            int[] at = l.first(Ladder.guess(DeviceTable.Tier.IGPU_LOW, pixels, false), Reach.FULL * 1000 / 60);
            assertEquals(Integer.toString(DeviceTable.IGPU_LOW_TABLE.renderDistance()), l.values(at).get("renderDistance"), pixels + " pixels");
            assertEquals("true", l.values(at).get(HardwareDefaults.LEAF_KEY));
        }
        // ... and a middle one is not far above it
        Ladder l = new Ladder(DeviceTable.IGPU_MID_TABLE, true, false, false, 8 * GB);
        assertTrue(Integer.parseInt(l.values(l.first(Ladder.guess(DeviceTable.Tier.IGPU_MID, 1920 * 1200, false), Reach.FULL * 1000 / 60)).get("renderDistance")) <= 12);
    }

    @Test
    void neverWorseThanHighestFps() {
        for (Computer c : computers()) {
            Ladder l = c.ladder(true);
            for (Ladder.Knob k : l.knobs) {
                assertEquals(0, k.sight()[0]);
                for (int i = 1; i < k.values().length; i++) assertTrue(k.sight()[i] > k.sight()[i - 1] && k.cpu()[i] >= k.cpu()[i - 1] && k.gpu()[i] >= k.gpu()[i - 1], k.key());
                if (k.key().equals("renderDistance")) assertEquals(c.row.renderDistance(), Integer.parseInt(k.values()[0]));
            }
            assertTrue(Integer.parseInt(l.fixed.get("simulationDistance")) <= DeviceTable.MOST_SIMULATION_DISTANCE);
        }
        assertEquals("16", last(new Ladder(DeviceTable.DISCRETE_HIGH_TABLE, true, false, true, 8 * GB).knobs.getFirst().values()), "Distant Land shows the rest");
        assertEquals("32", last(new Ladder(DeviceTable.DISCRETE_HIGH_TABLE, true, false, false, 8 * GB).knobs.getFirst().values()));
        assertEquals("8", last(new Ladder(DeviceTable.DISCRETE_LOW_TABLE, true, false, false, GB).knobs.getFirst().values()), "no memory for more");
    }

    /** One of our packs: whatever means another set of programs costs a late frame, so it stays while somebody plays. In menus its level moves rarely. */
    @Test
    void theProgramsOfAPackChangeOnlyInMenusAndItsLevelRarely() {
        String pack = "Antimatter Cinema", key = Goal.PACK + pack;
        for (boolean modern : new boolean[]{false, true}) for (double[] base : new double[][]{{1, .9, 240}, {1, 2.2, 240}, {1.3, 2.5, 60}, {2.2, 9, 60}}) {
            Ladder l = new Ladder(DeviceTable.DISCRETE_TABLE, modern, true, false, 4 * GB, pack);
            int level = -1;
            for (int i = 0; i < l.knobs.size(); i++) if (l.knobs.get(i).key().equals(key)) level = i;
            assertArrayEquals(new String[]{"low", "medium", "high"}, l.knobs.get(level).values());
            double time = 1000 / base[2];
            Reach reach = new Reach(l, l.first(new double[]{base[0], base[1]}, Reach.FULL * time));
            assertTrue(reach.at()[level] < 2, "nothing that cannot go down again comes from an estimate");
            int lastUp = -Reach.SLOW, moves = 0, lastUrgent = -Reach.URGENT;
            for (int s = 1; s <= 3600; s++) {
                double heavier = s / 400 % 2 == 1 ? 1.7 : 1;   // a village, then the open land, and again
                String what = base[1] + " ms at " + base[2] + " Hz, second " + s;
                int[] was = reach.at();
                reach.second(base[0] * l.work(was, 0), base[1] * heavier * l.work(was, 1), time, 0, false);
                int[] is = reach.at();
                boolean programs = was[level] != is[level];
                assertEquals(programs, reach.urgent(), what);
                if (programs) {
                    assertEquals(1, was[level] - is[level], what + ": one step, never up while playing");
                    assertTrue(s - lastUrgent >= Reach.URGENT, what + ": again after " + (s - lastUrgent));
                    lastUrgent = s;
                }
                if (s % 100 != 0) continue;
                reach.menu(time, .12);
                int[] then = reach.at();
                if (then[level] != is[level]) moves++;
                if (then[level] > is[level]) {
                    assertTrue(s - lastUp >= Reach.SLOW, what);
                    lastUp = s;
                }
            }
            assertTrue(moves <= 8, base[1] + " ms at " + base[2] + " Hz: " + moves + " changes of level in an hour with 36 menus");
        }
        assertTrue(new Ladder(DeviceTable.DISCRETE_TABLE, true, true, false, 4 * GB).knobs.stream().noneMatch(Ladder.Knob::slow), "other packs keep what the player has chosen");
    }

    /** Something else took half of the computer for a minute. Soon after it is gone, the next menu gives everything back; only the quality of a pack waits its three minutes. */
    @Test
    void aDisturbanceIsForgottenAtTheNextMenu() {
        for (String pack : new String[]{null, "Antimatter Cinema"}) {
            Ladder l = new Ladder(DeviceTable.DISCRETE_TABLE, true, true, false, 4 * GB, pack);
            double time = 1000. / 240;
            double[] base = {.5, 1.1};
            Reach reach = new Reach(l, l.plan(base, (Reach.FULL - .12) * time, null, null));
            int[] calm = reach.at();
            for (int s = 0; s < 60; s++) reach.second(base[0] * l.work(reach.at(), 0), base[1] * l.work(reach.at(), 1), time, 0, false);
            reach.menu(time, .12);
            double before = 0, after = 0;
            for (int i = 0; i < calm.length; i++) before += l.knobs.get(i).sight()[reach.at()[i]];
            for (int s = 0; s < 60; s++) reach.second(2.3 * base[0] * l.work(reach.at(), 0), 2.3 * base[1] * l.work(reach.at(), 1), time, 0, false);
            reach.menu(time, .12);   // a menu in the middle of it takes even more away
            for (int s = 0; s < (pack == null ? 30 : Reach.SLOW + 10); s++) reach.second(base[0] * l.work(reach.at(), 0), base[1] * l.work(reach.at(), 1), time, 0, false);
            reach.menu(time, .12);
            for (int i = 0; i < calm.length; i++) after += l.knobs.get(i).sight()[reach.at()[i]];
            assertTrue(after >= before - .03, pack + ": " + after + " of " + before + ", " + l.values(reach.at()));
        }
    }

    /** A whole picture was chosen in a calm place, then comes one that is far too much for it, and nobody opens a menu. */
    @Test
    void everyFrameLateIsWorseThanOne() {
        Ladder l = new Ladder(DeviceTable.DISCRETE_TABLE, true, true, false, 4 * GB, "Antimatter Vivid");
        double time = 1000. / 60;
        double[] base = {1.5, 3};
        int[] at = l.plan(base, (Reach.FULL - .12) * time, null, null);
        Reach reach = new Reach(l, at);
        for (int s = 0; s < 60; s++) assertFalse(reach.second(base[0] * l.work(reach.at(), 0), base[1] * l.work(reach.at(), 1), time, 0, false) && reach.urgent(), "calm");
        int late = 0, steps = 0;
        for (int s = 0; s < 600; s++) {
            double gpu = base[1] * 2.6 * l.work(reach.at(), 1);
            if (gpu > time) late++;
            if (reach.second(base[0] * l.work(reach.at(), 0), gpu, time, 0, false) && reach.urgent()) steps++;
        }
        assertTrue(steps >= 1 && steps <= 4, steps + " steps");
        assertTrue(base[1] * 2.6 * l.work(reach.at(), 1) <= Reach.HIGH * time, "the rate is held again");
        assertTrue(late < 200, late + " late seconds of 600");
        // The heavy place is behind them: nothing of the programs comes back while playing.
        int[] then = reach.at();
        for (int s = 0; s < 1200; s++) reach.second(base[0] * l.work(reach.at(), 0), base[1] * l.work(reach.at(), 1), time, 0, false);
        for (int i = 0; i < then.length; i++) if (then[i] < at[i] && l.knobs.get(i).slow()) assertTrue(reach.at()[i] < at[i], l.knobs.get(i).key());
    }

    private static String last(String[] v) {
        return v[v.length - 1];
    }
}
