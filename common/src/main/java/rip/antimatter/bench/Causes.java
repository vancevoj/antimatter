package rip.antimatter.bench;

import java.util.Map;
import java.util.TreeMap;

/**
 * Why the frames of one test take as long as they do: how often the graphics card was what the game waited for, how long
 * the game's own thread worked, and what was going on in the long frames that make the 1% low. Counts and times only.
 */
final class Causes {
    /** Results of the graphics card come a few frames late. */
    private static final int RING = 32;
    /** A frame that takes this many times the usual one counts as long. */
    private static final double LONG = 1.8;
    private final long[] index = new long[RING], took = new long[RING], worked = new long[RING], drew = new long[RING], handed = new long[RING];
    private final boolean[] collected = new boolean[RING], late = new boolean[RING];
    private double usual;
    private long frames, work, timed, bound, graphics;
    private int long_, byCollector, byGraphics, byThread, byWaiting, atScreen;

    Causes() {
        java.util.Arrays.fill(index, -1);
    }

    /** A frame is over. {@code cpu}: what the game's thread worked in it, below 0 where that is not known. {@code gc}: the collector ran. {@code swap}: how long handing it to the screen took. */
    void frame(long number, long ns, long cpu, boolean gc, long swap) {
        if (ns <= 0) return;
        int i = (int) (number & RING - 1);
        close(i);
        index[i] = number;
        took[i] = ns;
        worked[i] = cpu;
        drew[i] = 0;
        handed[i] = swap;
        collected[i] = gc;
        late[i] = frames > 30 && ns > LONG * usual;
        usual = frames == 0 ? ns : usual + (Math.min(ns, 4 * usual) - usual) * (frames < 100 ? .1 : .02);
        frames++;
        if (cpu > 0) work += cpu;
    }

    /** The graphics card worked {@code ns} on frame {@code number}. */
    void graphics(long number, long ns) {
        int i = (int) (number & RING - 1);
        if (number < 0 || index[i] != number || drew[i] != 0 || ns <= 0) return;
        drew[i] = ns;
        timed++;
        graphics += ns;
        if (ns >= .9 * took[i]) bound++;
    }

    private void close(int i) {
        if (index[i] < 0 || !late[i]) return;
        late[i] = false;
        long_++;
        if (collected[i]) byCollector++;
        else if (drew[i] >= .7 * took[i]) byGraphics++;
        else if (worked[i] >= .7 * took[i]) byThread++;
        else {
            byWaiting++;
            if (handed[i] >= .5 * took[i]) atScreen++; // the driver or the screen was not ready for it; otherwise something took the processor away
        }
    }

    Map<String, Object> values() {
        for (int i = 0; i < RING; i++) close(i);
        TreeMap<String, Object> out = new TreeMap<String, Object>();
        if (frames > 0 && work > 0) out.put("threadMs", Samples.round(work / 1e6 / frames));
        if (timed > 0) {
            out.put("graphicsMs", Samples.round(graphics / 1e6 / timed));
            out.put("graphicsBound", Samples.round((double) bound / timed));
        }
        out.put("longFrames", long_);
        out.put("longCollector", byCollector);
        out.put("longGraphics", byGraphics);
        out.put("longThread", byThread);
        out.put("longWaiting", byWaiting);
        out.put("longAtScreen", atScreen);
        return out;
    }
}
