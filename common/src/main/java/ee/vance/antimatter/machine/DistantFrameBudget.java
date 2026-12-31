package ee.vance.antimatter.machine;

import java.util.Arrays;

/** Two-second intervals of actual play. No per-frame allocations, sorting or GPU sampling. */
final class DistantFrameBudget {
    static final long WINDOW = 2_000_000_000L;
    private final int[] bins = new int[1025]; // quarter milliseconds up to 256 ms
    private int frames;
    private long elapsed;

    void reset() {
        if (frames != 0) Arrays.fill(bins, 0);
        frames = 0;
        elapsed = 0;
    }

    Sample record(long interval, double targetMs) {
        bins[(int) Math.min(1024L, interval / 250_000L)]++;
        frames++;
        elapsed += interval;
        if (elapsed < WINDOW) return null;
        double p95 = percentile(95);
        // At least three frames must be that slow. A single stall cannot supply the tail signal.
        var sample = new Sample(percentile(50), p95, targetMs, frames >= 200 ? percentile(99) : Double.NaN);
        reset();
        return sample;
    }

    private double percentile(int percent) {
        int rank = (frames * percent + 99) / 100;
        for (int i = 0; i < bins.length; i++) {
            rank -= bins[i];
            if (rank <= 0) return i * 0.25 + 0.125;
        }
        return 256;
    }

    record Sample(double median, double p95, double target, double p99) {
        Sample(double median, double p95, double target) {
            this(median, p95, target, Double.NaN);
        }

        boolean pressure() {
            return median > 1.08 * target || p95 > 1.65 * target || p95 > Math.max(8, 2 * median);
        }

        boolean recovered() {
            return median < target * 1.03 && p95 < target * 1.45 && p95 < Math.max(7, 1.8 * median);
        }
    }

    enum Action { KEEP, REDUCE, ACCEPT, RELAX, REVERT, RESTORE }

    /** Compare two baseline windows with two at reduced duty. Back off for a minute after a failed trial. */
    static class Policy {
        private Sample first;
        private Sample baseline;
        private double baselineCpu, firstCpu;
        private int good;
        private boolean accepted;
        private int cooldown;

        boolean limited() {
            return baseline != null;
        }

        boolean needsCpu(Sample current) {
            return cooldown == 0 && (limited() || pressure(current));
        }

        boolean pressure(Sample current) {
            return current.pressure();
        }

        boolean improved(Sample baseline, Sample trial) {
            return (trial.p95 <= 0.9 * baseline.p95 || trial.median <= 0.9 * baseline.median)
                    && trial.p95 <= 1.03 * baseline.p95 && trial.median <= 1.03 * baseline.median;
        }

        Action recovery(Sample current) {
            good = current.recovered() ? good + 1 : 0;
            return good >= 3 ? reset(5) : Action.KEEP;
        }

        Action observe(Sample current, double cores) {
            if (cooldown > 0) {
                cooldown--;
                return Action.KEEP;
            }
            if (!Double.isFinite(cores) || cores < (limited() ? 0.2 : 0.75)) {
                return reset(limited() ? 5 : 0);
            }
            if (accepted) return recovery(current);
            if (!limited() && !pressure(current)) return reset(0);
            if (first == null) {
                first = current;
                firstCpu = cores;
                return Action.KEEP;
            }
            double avgCpu = (firstCpu + cores) / 2;
            double median = (first.median + current.median) / 2;
            double p95 = (first.p95 + current.p95) / 2;
            var average = new Sample(median, p95, current.target, (first.p99 + current.p99) / 2);
            first = null;
            if (!limited()) {
                baseline = average;
                baselineCpu = avgCpu;
                return Action.REDUCE;
            }
            if (avgCpu <= 0.90 * baselineCpu && improved(baseline, average)) {
                accepted = true;
                return Action.ACCEPT;
            }
            reset(30);
            return Action.REVERT;
        }

        Action reset(int skip) {
            boolean release = limited();
            baseline = first = null;
            accepted = false;
            good = 0;
            cooldown = skip;
            return release ? Action.RESTORE : Action.KEEP;
        }
    }
}
