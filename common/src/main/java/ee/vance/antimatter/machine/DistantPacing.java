package ee.vance.antimatter.machine;

import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

import java.lang.management.ManagementFactory;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Opt-in, reversible background duty control. Only the client thread interacts with the DH API. */
public final class DistantPacing {
    private static final Feature FEATURE = Feature.DISTANT_PACING;
    private final DistantRatio ratio;
    private final DistantFrameBudget window = new DistantFrameBudget();
    private final DistantFrameBudget.Policy policy;
    private final BooleanSupplier enabled;
    private Object level;
    private long previous;
    private double targetMs;
    private Workers before;
    private CompletableFuture<Workers> pending;
    private long requested;
    private DistantFrameBudget.Sample sample;
    private boolean stopped;

    private DistantPacing(DistantRatio ratio, DistantFrameBudget.Policy policy, BooleanSupplier enabled) {
        this.ratio = ratio;
        this.policy = policy;
        this.enabled = enabled;
    }

    public static void install() {
        install(new DistantFrameBudget.Policy(), FEATURE::on);
    }

    static void install(DistantFrameBudget.Policy policy, BooleanSupplier enabled) {
        try {
            if (!enabled.getAsBoolean() || !ModList.get().isLoaded("distanthorizons")) return;
            if (!ManagementFactory.getThreadMXBean().isThreadCpuTimeEnabled()) {
                Guard.disable(FEATURE, "Worker CPU measurements unavailable");
                return;
            }
            var field = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed").getField("configs");
            var configs = field.get(null);
            var value = configs == null ? null : DistantRatio.open(field.getType(), configs);
            if (value == null) {
                Guard.disable(FEATURE, "Distant Horizons runtime ratio unavailable, low or already controlled");
                return;
            }
            var pacing = new DistantPacing(value, policy, enabled);
            NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> pacing.pause());
            NeoForge.EVENT_BUS.addListener(GameShuttingDownEvent.class, e -> pacing.pause());
            NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> pacing.frame());
            Log.info("Distant Horizons pacing enabled. Measuring gameplay before requesting any change.");
        } catch (Throwable t) {
            Guard.fail(FEATURE, t);
        }
    }

    private void frame() {
        if (stopped) return;
        try {
            var mc = Minecraft.getInstance();
            if (!enabled.getAsBoolean() || mc.level == null || mc.player == null || mc.screen != null || mc.getOverlay() != null
                    || mc.isPaused() || !mc.isWindowActive()) {
                if (level != null) pause();
                return;
            }
            long now = System.nanoTime();
            if (level != mc.level || now - previous > 1_000_000_000L) {
                if (level != null) pause();
                if (stopped) return;
                level = mc.level;
                previous = now;
                targetMs = ShaderBridge.targetIntervalNs() / 1e6;
                request(now, null);
                return;
            }
            if (pending != null && pending.isDone()) {
                var after = pending.join();
                pending = null;
                if (sample != null) {
                    double cores = after.since(before);
                    if (now - requested > 500_000_000L) cores = Double.NaN;
                    if (!apply(policy.observe(sample, cores))) {
                        stop("Runtime ratio changed, unavailable or slow to apply");
                        return;
                    }
                }
                before = after;
            }
            var complete = window.record(now - previous, targetMs);
            previous = now;
            if (complete != null) {
                if (pending != null) {
                    stop("Worker timing stale");
                    return;
                }
                // No more worker scans during smooth frames or a cooldown. A later pressure burst
                // needs a fresh CPU baseline before it can trigger a trial.
                if (!policy.needsCpu(complete)) {
                    before = null;
                    policy.observe(complete, 0);
                    return;
                }
                if (!ratio.current()) {
                    stop("Another setting took precedence");
                    return;
                }
                request(now, before == null ? null : complete);
            }
        } catch (Throwable t) {
            stopped = true;
            pause();
            Guard.fail(FEATURE, t);
        }
    }

    private boolean apply(DistantFrameBudget.Action action) throws ReflectiveOperationException {
        return switch (action) {
            case KEEP -> true;
            case ACCEPT -> {
                Log.info("Distant Horizons pacing kept a lower runtime share after frame and CPU gains");
                yield true;
            }
            case REDUCE, RELAX -> {
                long start = System.nanoTime();
                boolean ok = action == DistantFrameBudget.Action.REDUCE ? ratio.reduce() : ratio.relax();
                long elapsed = System.nanoTime() - start;
                if (ok) Log.info("Distant Horizons pacing " + (action == DistantFrameBudget.Action.REDUCE
                        ? "trial started" : "recovery") + " at runtime ratio " + ratio.requested()
                        + ", API call took " + elapsed / 1000 + " us");
                yield ok && elapsed < 5_000_000;
            }
            case REVERT, RESTORE -> {
                boolean ok = ratio.release();
                if (ok) Log.info("Distant Horizons pacing released its runtime share (" + action + ")");
                yield ok;
            }
        };
    }

    private void stop(String reason) {
        stopped = true;
        pause();
        Guard.disable(FEATURE, reason);
    }

    private void pause() {
        level = null;
        before = null;
        if (pending != null) pending.cancel(false);
        pending = null;
        sample = null;
        window.reset();
        policy.reset(0);
        try {
            if (!ratio.release()) {
                stopped = true;
                Guard.disable(FEATURE, "Runtime override changed or could not be released");
            }
        } catch (Throwable t) {
            stopped = true;
            Guard.fail(FEATURE, t);
        }
    }

    private void request(long now, DistantFrameBudget.Sample completed) {
        sample = completed;
        requested = now;
        pending = CompletableFuture.supplyAsync(Workers::read, Util.backgroundExecutor());
    }

    /** Occasional zero-depth thread snapshots on an existing worker. Missing threads contribute no CPU. */
    record Workers(long time, Map<Long, Long> nanos) {
        static Workers read() {
            var bean = ManagementFactory.getThreadMXBean();
            var times = new HashMap<Long, Long>();
            for (var thread : bean.getThreadInfo(bean.getAllThreadIds(), 0)) {
                if (thread == null || !thread.getThreadName().startsWith("DH-World Gen Thread")) continue;
                long id = thread.getThreadId();
                long value = bean.getThreadCpuTime(id);
                if (value >= 0) times.put(id, value);
            }
            return new Workers(System.nanoTime(), times);
        }

        double since(Workers old) {
            long duration = time - old.time;
            if (Math.abs(duration - DistantFrameBudget.WINDOW) > 500_000_000L) return Double.NaN;
            long sum = 0;
            for (var entry : nanos.entrySet()) {
                long end = entry.getValue();
                sum += Math.max(0L, end - old.nanos.getOrDefault(entry.getKey(), end));
            }
            return (double) sum / duration;
        }
    }
}
