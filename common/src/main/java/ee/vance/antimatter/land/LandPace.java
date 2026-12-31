package ee.vance.antimatter.land;

/**
 * Fits the land to the computer while the game runs. Two things are measured, nothing is guessed from names:
 * <ul>
 * <li>what drawing the land costs in a frame. Above the allowance the land gets coarser and then shorter, far below it
 * finer first and then longer;</li>
 * <li>what making the land costs. The workers rest for a moment again and again, and the frames with and without them
 * are compared. When their work can be felt there are fewer of them, otherwise more.</li>
 * </ul>
 */
public final class LandPace {
    static final long WORK = 1_000_000_000L, REST = 250_000_000L;
    private static final double STEP = 1.2, COARSEST = 9;
    private final int mostWorkers, mostRange;
    /** What the player wants, 0: the computer finds it out. */
    private int wishRange;
    private double wishPixels;
    private int wishSpeed;
    private final double finest, fine, firstPixels;
    private final int firstRange;
    // drawing
    private double pixels;
    private int range;
    private final LandCost cost = new LandCost();
    private double mean;
    private int calm;
    private double dearPixels;
    private long dearUntil;
    // making
    private int workers = 1, pause;
    private boolean resting;
    private long phaseEnd, workTime, workFrames, restTime, restFrames;
    private int rounds;

    /**
     * @param pixels    how wide a column may be on the screen at the start
     * @param fine      the land gets this fine before it goes farther than at the start: what is near is seen most
     * @param finest    and how fine it may get
     * @param range     how far the land goes at the start, in blocks
     * @param mostRange and how far it may go
     */
    public LandPace(double pixels, double fine, double finest, int range, int mostRange, int mostWorkers) {
        this.pixels = firstPixels = pixels;
        this.fine = fine;
        this.finest = finest;
        this.range = firstRange = range;
        this.mostRange = mostRange;
        this.mostWorkers = Math.max(1, mostWorkers);
    }

    LandPace(double pixels, double finest, int range, int mostRange, int mostWorkers) {
        this(pixels, pixels, finest, range, mostRange, mostWorkers);
    }

    /** What a computer starts with. The rest it finds out itself: a card that is too slow for it has coarser land after a few seconds. */
    public static LandPace forCard(boolean integrated, long videoMemoryKb, int threads, long heap) {
        int most = Math.max(1, Math.min(threads / 2 - 1, heap < 3L << 30 ? 2 : 8));
        return (integrated ? new LandPace(4, 3, 2.2, 2048, 4096, most) : videoMemoryKb > 0 && videoMemoryKb < 5L << 20 ? new LandPace(3, 2.2, 1.7, 4096, 8192, most) : new LandPace(2.2, 1.8, 1.3, 4096, 16384, most)).begin(threads);
    }

    /** With a shader pack every pixel of land costs many times as much, and every piece is a draw of its own. */
    public static LandPace forPack(boolean integrated, int threads, long heap) {
        int most = Math.max(1, Math.min(threads / 2 - 1, heap < 3L << 30 ? 2 : 8));
        return (integrated ? new LandPace(6, 5, 2048, 2048, most) : new LandPace(4, 3, 4096, 8192, most)).begin(threads);
    }

    /** One worker for every six threads of the processor: they hardly miss it, and the land stands in seconds. If frames do feel it, there are fewer soon ({@link #judge}). */
    private LandPace begin(int threads) {
        workers = ee.vance.antimatter.plain.Old.clamp(threads / 6, 1, mostWorkers);
        return this;
    }

    /** @param range in blocks, 0: automatic. pixels: how wide columns are on the screen, 0: automatic. speed: 1 gentle, 2 as fast as possible, 0: automatic */
    public void wish(int range, double pixels, int speed) {
        wishRange = range;
        wishPixels = pixels;
        wishSpeed = speed;
    }

    /** Nine parts of a hundred of the frame. At a thousand frames a second a little more, else there would be next to nothing to see. */
    public static long allowance(long frame) {
        return ee.vance.antimatter.plain.Old.clamp(frame * 9 / 100, 140_000L, 900_000L);
    }

    /** Set while the player wants the best picture at a fixed rate: what the land may cost then, in nanoseconds. 0: {@link #allowance}, less than 0: nothing changes now. */
    private long budget;
    private boolean less = true;

    /** @param less whether the land has to become less when it costs more. A card that has little to do runs slower, and the same land costs more time without being in anybody's way. */
    public void budget(long nanos, boolean less) {
        if (budget == 0 && nanos != 0) {   // what the highest frame rate has cut away is not the start of the best picture
            pixels = Math.min(pixels, firstPixels);
            range = Math.max(range, firstRange);
            dearUntil = 0;
            calm = 0;
        }
        budget = nanos;
        this.less = less;
    }

    /** Whether the land is to be drawn twice in this frame, to measure it (LandCost). */
    public boolean twice() {
        return cost.twice();
    }

    /** What the land costs on the graphics card, in nanoseconds a frame. */
    public double cost() {
        return cost.cost();
    }

    /**
     * One frame is over.
     *
     * @param frame   how long it took
     * @param spent   what the render thread did for the land in it
     * @param missing whether pieces in view are still being made
     */
    public void frame(long now, long frame, long spent, boolean missing) {
        if (frame <= 0 || frame > 250_000_000L) { // a pause, not a frame
            cost.frame(now, 0);
            return;
        }
        making(now, frame, missing);
        mean += (frame - mean) / (mean == 0 ? 1 : 64);
        if (cost.frame(now, frame)) drawing(now, (long) mean, (long) cost.cost() + spent, missing);
    }

    /** Who chooses High or Ultra wants to see it. Within the usual allowance the land would only get shorter for it, down to a thousand blocks. */
    private double patience() {
        return wishPixels <= 0 || wishPixels >= 4 ? 1 : wishPixels < 2.5 ? 4 : 2;
    }

    private void drawing(long now, long frame, long cost, boolean missing) {
        if (budget < 0) {
            calm = 0;
            return;
        }
        long allowed = budget > 0 ? budget : (long) (allowance(frame) * patience());
        if (cost > allowed * 5 / 4) {
            calm = 0;
            if (!less) return;
            dearPixels = pixels;
            dearUntil = now + 60_000_000_000L;
            // The cost goes with the number of columns: with the square of their width.
            if (pixels < COARSEST) pixels = Math.min(COARSEST, pixels * ee.vance.antimatter.plain.Old.clamp(Math.sqrt((double) cost / allowed), 1.1, 1.6));
            else range = Math.max(1024, range / 2);
            return;
        }
        if (missing || cost > allowed * 3 / 5) {
            calm = 0;
            return;
        }
        if (++calm < 2) return;
        calm = 0;
        if (pixels <= Math.max(fine, wishPixels) && range < mostRange) {
            range = Math.min(mostRange, range * 2);
            return;
        }
        double next = Math.max(finest, pixels / STEP);
        // What was too dear a moment ago is not tried again at once.
        if (now < dearUntil && next <= dearPixels) return;
        pixels = next;
    }

    private void making(long now, long frame, boolean missing) {
        if (!missing) {
            // Nothing to make: a later round starts afresh with what was learned.
            resting = false;
            phaseEnd = 0;
            return;
        }
        if (phaseEnd == 0) phaseEnd = now + WORK;
        if (resting) {
            restTime += frame;
            restFrames++;
        } else {
            workTime += frame;
            workFrames++;
        }
        if (now < phaseEnd) return;
        resting = !resting;
        phaseEnd = now + (resting ? REST : WORK);
        if (resting || ++rounds < 4) return;
        rounds = 0;
        if (workFrames >= 20 && restFrames >= 5) judge((double) workTime / workFrames / ((double) restTime / restFrames) - 1);
        workTime = workFrames = restTime = restFrames = 0;
    }

    /** @param harm how much longer frames are while the workers work: 0.05 is five parts of a hundred */
    void judge(double harm) {
        if (harm > .05) {
            if (workers > 1) workers--;
            else pause = Math.min(8, pause * 2 + 1);
        } else if (harm < .02) {
            if (pause > 0) pause /= 2;
            else workers = Math.min(mostWorkers, workers + 1);
        }
    }

    /** The land does not fit into its memory. */
    public void tooMuch() {
        dearPixels = pixels;
        dearUntil = System.nanoTime() + 60_000_000_000L;
        if (pixels < COARSEST) pixels = Math.min(COARSEST, pixels * STEP);
        else range = Math.max(1024, range / 2);
    }

    /** How many pieces may be made at the same time while somebody plays. */
    public int workers() {
        return wishSpeed == 1 ? 1 : wishSpeed == 2 ? mostWorkers : resting ? 0 : workers;
    }

    /** While the world is loading nobody sees frames: as many as this computer may ever use. */
    public int workersWhileLoading() {
        return wishSpeed == 1 ? Math.max(1, mostWorkers / 2) : mostWorkers;
    }

    /** After a piece a worker sleeps for this many times what the piece took. */
    public int pause() {
        return wishSpeed == 1 ? Math.max(3, pause) : wishSpeed == 2 ? 0 : pause;
    }

    public double pixels() {
        return wishPixels > 0 ? wishPixels : pixels;
    }

    public int range() {
        return wishRange > 0 ? wishRange : range;
    }
}
