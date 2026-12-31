package ee.vance.antimatter.land;

import ee.vance.antimatter.core.Log;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * How many real chunks a computer gets when a server sends the land beyond them. The picture is nearly the same with fewer, but real chunks
 * cost far more: twelve instead of 24 gave a small graphics chip a third more frames and half the stutter. So when the computer does not
 * reach what the player's display can show, or stutters, the client asks the server for a smaller view distance, a ring at a time, and goes
 * back when that did not help. The setting of the player stays as it is and is never exceeded.
 * <p>
 * A slow computer must not be a disadvantage in a fight: the server sends other players only as far as the client asks for chunks. So the
 * server says how many it takes to see everybody who would be in sight, and the client never asks for fewer. When it says nothing, the client
 * asks for everything.
 */
final class LandNear {
    /** Never fewer than this, whatever the server says. */
    static final int LEAST = 12, MIDDLE = 16;
    private static final long WINDOW = 5_000_000_000L, RING = 700_000_000L;
    /** The world is still arriving for so long. Those frames say nothing about the ones after them. */
    static final long ARRIVAL = 45_000_000_000L;
    /** So much of a minute may be lost in late frames, in nanoseconds. */
    private static final double LOST = 1e9;

    private int wanted = Integer.MAX_VALUE, now = Integer.MAX_VALUE, told;
    // this window
    private long end, ring, begun;
    private int frames;
    private double sum, lost, usual;
    // what came of it
    private int late, calm, rest, trial;
    private double beforeMean, beforeLost, mean, stutter;
    private boolean raised, settled;

    /** {@code start}: what this computer needed the last time, 0: nothing known. */
    LandNear(int start) {
        // Hardly anything has arrived yet: the first question goes for all rings at once.
        if (start >= LEAST) wanted = now = start;
    }

    /** What the last session needs to know: 0 when the player's own setting is fine. */
    int learned() {
        return wanted == Integer.MAX_VALUE ? 0 : wanted;
    }

    static int read(Path land) {
        try {
            return Integer.parseInt(Files.readString(land.resolve("near.txt")).trim());
        } catch (IOException | NumberFormatException e) {
            return 0;
        }
    }

    void write(Path land) {
        try {
            Files.createDirectories(land);
            Files.writeString(land.resolve("near.txt"), learned() + "\n");
        } catch (IOException e) {
            Log.warn("Distant land: near.txt is not saved: " + e);
        }
    }

    /** The view distance to ask for. {@code own}: the player's setting, {@code least}: what the server says, 0: nothing. */
    int chunks(int own, int least) {
        return least == 0 ? own : Math.min(own, Math.max(now, least));
    }

    /**
     * One frame is over.
     *
     * @param goal how long a frame may take, in nanoseconds: what the display can show, or the limit the player has set
     * @param own  the player's setting
     * @param least what the server says is needed to see everybody, 0: nothing
     * @param busy the world is still loading
     * @return true when the server has to be asked for another distance
     */
    boolean frame(long time, long frame, long goal, int own, int least, boolean busy) {
        boolean ask = move(time, own, least);
        if (begun == 0) begun = time;
        if (busy || time - begun < ARRIVAL || frame <= 0 || frame > 1_000_000_000L) {
            end = 0;
            return ask;
        }
        if (end == 0) {
            end = time + WINDOW;
            frames = 0;
            sum = lost = 0;
        }
        usual += (frame - usual) / (usual == 0 ? 1 : 200);
        frames++;
        sum += frame;
        if (frame > 2 * usual && frame > usual + 10e6) lost += frame - usual;
        if (time >= end) {
            // Held up for another player, or by a server that says nothing: then it is not known what fewer would bring.
            if (least > 0 && told <= Math.min(own, wanted)) window(sum / frames, lost * 60e9 / WINDOW, goal, own);
            end = 0;
        }
        return ask;
    }

    /** Goes a ring at a time: many chunks that come or go at once would be a hitch of their own. Only for another player nothing waits. */
    private boolean move(long time, int own, int least) {
        int floor = least == 0 ? own : Math.min(own, least), goal = Math.max(floor, Math.min(own, wanted)), at = Math.min(own, now), before = told;
        if (at < floor) at = floor;
        else if (at != goal && time >= ring) {
            ring = time + RING;
            at += at > goal ? -1 : 1;
            rest = 2;
        }
        now = at == own && wanted >= own ? Integer.MAX_VALUE : at;
        told = chunks(own, least);
        return told != before;
    }

    private void window(double mean, double lost, long goal, int own) {
        // The windows in which chunks go or come by this say nothing.
        if (rest > 0) {
            rest--;
            return;
        }
        boolean bad = lost > LOST || mean > goal * 1.12;
        late = bad ? late + 1 : Math.max(0, late - 1);
        calm = bad ? 0 : calm + 1;
        this.mean += (mean - this.mean) / (this.mean == 0 ? 1 : 3);
        stutter += (lost - stutter) / 3;
        if (trial > 0) {
            if (--trial > 0) return;
            // Fewer chunks have to be worth it, or the player keeps them.
            boolean better = this.mean < beforeMean * .9 || beforeLost > LOST / 2 && stutter < beforeLost * .7;
            if (!better) {
                wanted = Integer.MAX_VALUE;
                settled = true;
            }
            late = 0;
            return;
        }
        int at = Math.min(own, wanted);
        if (late >= 3 && !settled && at > LEAST) {
            beforeMean = this.mean;
            beforeLost = stutter;
            wanted = at > MIDDLE ? MIDDLE : LEAST;
            trial = 6;
            late = 0;
        } else if (calm >= 120 && !raised && wanted != Integer.MAX_VALUE) {
            // Ten good minutes: perhaps it was something else. Once a session.
            raised = true;
            calm = 0;
            wanted = wanted < MIDDLE ? MIDDLE : Integer.MAX_VALUE;
        }
    }
}
