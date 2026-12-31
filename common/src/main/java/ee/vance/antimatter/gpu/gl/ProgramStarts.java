package ee.vance.antimatter.gpu.gl;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Programs the driver works on before anybody needs them. Whoever knows the sources of a program that will be linked soon (a shader pack
 * being loaded) starts it here: compile and link are issued and nothing is asked, so the driver can work on all of them at once and the frames
 * go on. {@link #poll}, once a frame, asks which are finished without waiting and keeps their binaries. When the program is linked for
 * real, {@link ProgramCache} finds the binary here under the same key. One that is still at work then is waited for, never compiled twice.
 *
 * <p>A driver that compiles only inside the call gets one program per {@link #poll}, so the work is spread over frames.
 *
 * <p>Render thread. The rules stand apart from the calls to the driver ({@link Driver}) and are tested without one.
 */
public final class ProgramStarts {
    /** Binaries kept in memory until their program is linked; above this the oldest go (they are on disk too). */
    static final long MAX_BYTES = 64L << 20;
    /** Taking in finished programs stops after this long in one call, at least one is taken. */
    static final long BUDGET_NS = 2_000_000;

    /** What the rules need from the driver and the disk. */
    interface Driver {
        /** Several programs at once, on threads of the driver's own. */
        boolean parallel();

        /** Compile and link issued, nothing asked: the program's number. */
        int start(Sources s);

        /** Whether the driver has finished it, asked without waiting. */
        boolean done(int program);

        /** The finished program's binary as on disk, null when it did not link; waits when it is still at work. The program is gone afterwards. */
        byte[] take(int program);

        /** Given up: the program is deleted. */
        void drop(int program);

        boolean onDisk(String key);

        void save(String key, byte[] binary);

        long nanos();
    }

    /** {@code gsh} may be null. A compute program has {@code csh} and nothing else. */
    record Sources(String vsh, String gsh, String fsh, String csh, List<String> attributes) {
    }

    private record Waiting(String key, Sources sources) {
    }

    private final Driver driver;
    private final Map<String, Integer> running = new LinkedHashMap<>();
    private final ArrayDeque<Waiting> waiting = new ArrayDeque<>();
    private final Map<String, byte[]> ready = new LinkedHashMap<>();
    private long readyBytes;
    private int started, used, waitedFor, failed;

    ProgramStarts(Driver driver) {
        this.driver = driver;
    }

    /** A program that will be linked soon under this key. */
    void start(String key, Sources s) {
        if (running.containsKey(key) || ready.containsKey(key) || isWaiting(key) || driver.onDisk(key)) return;
        started++;
        if (driver.parallel()) running.put(key, driver.start(s));
        else waiting.add(new Waiting(key, s));
    }

    private boolean isWaiting(String key) {
        for (Waiting w : waiting) if (w.key.equals(key)) return true;
        return false;
    }

    /** Takes in what is finished, without waiting for the rest: how many are still to come. */
    int poll() {
        if (running.isEmpty() && waiting.isEmpty()) return 0;
        long t0 = driver.nanos();
        if (!driver.parallel()) {
            Waiting w = waiting.poll(); // the driver works inside these calls: one a frame
            if (w != null) keep(w.key, driver.take(driver.start(w.sources)));
            return waiting.size();
        }
        for (Iterator<Map.Entry<String, Integer>> it = running.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Integer> e = it.next();
            if (!driver.done(e.getValue())) continue;
            it.remove();
            keep(e.getKey(), driver.take(e.getValue()));
            if (driver.nanos() - t0 > BUDGET_NS) break;
        }
        return running.size();
    }

    private void keep(String key, byte[] binary) {
        if (binary == null) {
            failed++; // the real link compiles it again and says what is wrong
            return;
        }
        driver.save(key, binary);
        ready.put(key, binary);
        readyBytes += binary.length;
        for (Iterator<byte[]> it = ready.values().iterator(); readyBytes > MAX_BYTES && ready.size() > 1; ) {
            readyBytes -= it.next().length;
            it.remove();
        }
    }

    /** The program is linked now: its binary, or null when it was not started here (or did not link). Waits for one that is at work. */
    byte[] need(String key) {
        Integer program = running.remove(key);
        if (program != null) {
            if (!driver.done(program)) waitedFor++;
            keep(key, driver.take(program));
        }
        // one that has not begun yet is no quicker here than by the link itself
        waiting.removeIf(w -> w.key.equals(key));
        byte[] b = ready.remove(key);
        if (b != null) {
            readyBytes -= b.length;
            used++;
        }
        return b;
    }

    /** Nobody will ask for them any more (another pack was chosen meanwhile). What is finished stays on disk. */
    void forget() {
        for (int p : running.values()) driver.drop(p);
        running.clear();
        waiting.clear();
        ready.clear();
        readyBytes = 0;
    }

    /** For logs, or null when nothing was started. */
    String stats() {
        return started == 0 ? null : started + " started ahead, " + used + " of them used" + (waitedFor > 0 ? ", " + waitedFor + " waited for" : "")
                + (failed > 0 ? ", " + failed + " did not link" : "");
    }
}
