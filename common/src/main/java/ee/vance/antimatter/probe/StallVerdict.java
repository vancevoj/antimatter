package ee.vance.antimatter.probe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * The decisions behind GPU stall self-healing, free of the game so they can be tested.
 *
 * <p>A false positive switches off the store's biggest speedups, so a stall counts only when everything says the GPU,
 * not the CPU, held the render thread: inside the graphics driver on two samples a second apart, at least 2 s into
 * the frame, the render thread mostly asleep (a GPU wait sleeps in the kernel; a software rasteriser, a shader compile
 * or a loaded machine burns CPU), the window focused and not minimized. Within 10 s of a world join or a resource
 * reload (first uploads, the driver's first shader variants), or in a frame that made or first drew shader programs, it
 * takes 5 s on a hardware GPU and never counts on a software renderer (llvmpipe compiles inside draws for seconds): the
 * Meteor Lake i915 hang started at the very first world frame, the frame that first draws the terrain variants (the
 * render thread sat in glfwSwapBuffers for 20 s using no CPU), and rules that ignored that frame let it freeze the join.
 *
 * <p>Memory ({@link Memory}): software renderers never remember. Otherwise a path stays off for later launches only
 * after it stepped aside in two separate sessions, or at once after a confirmed GPU reset. A remembered path is off for
 * 3 launches, then tried again once; if that launch steps it aside again it is remembered at once, else it is back.
 */
final class StallVerdict {
    static final long SEC = 1_000_000_000L;
    static final long MIN_STALL_NS = 2 * SEC;
    /** Render thread CPU over the stall window above this share: CPU work, not a GPU wait. */
    static final double CPU_SHARE = 0.5;
    static final long QUIET_NS = 10 * SEC;
    /** Inside that window a driver stall counts from this long (hardware GPUs only). */
    static final long QUIET_MIN_STALL_NS = 5 * SEC;
    /**
     * A counted driver stall whose frame lasted this long on a hardware GPU is a GPU reset, as good as the driver saying
     * so: i915 resets a hung context after its timeout (about 20 s, then Mesa recreates the context), and a
     * context that is not robust never reports it. Remembered at once, so the next launch does not freeze first.
     */
    static final long HANG_NS = 10 * SEC;

    static boolean hang(long frameNs, boolean software) {
        return !software && frameNs >= HANG_NS;
    }

    private StallVerdict() {
    }

    /**
     * Why a stall is not counted as a GPU stall, or null when it is one.
     *
     * @param stallNs   how long no frame has finished
     * @param windowNs  how long the render thread has been seen in this same driver call (the CPU window)
     * @param cpuNs     render thread CPU time over that window, or -1 when the JVM cannot tell
     * @param call      the GL or GLFW call the render thread is in on this sample and the previous one (same stack), or null
     * @param focused   the window has focus
     * @param minimized the window is minimized
     * @param quiet     within 10 s of a world join or a resource reload
     * @param compiled  the stalled frame made shader programs or drew with one for the first time
     * @param software  the renderer is a software rasteriser
     */
    static String notGpu(long stallNs, long windowNs, long cpuNs, String call, boolean focused, boolean minimized, boolean quiet,
                         boolean compiled, boolean software) {
        if (stallNs < MIN_STALL_NS) {
            return "shorter than 2 s";
        }
        if (call == null) {
            return "not inside the graphics driver";
        }
        if (call.contains("Shader") || call.contains("Program") || call.contains("Pipeline")) {
            return "a shader compile or link";
        }
        // Windows keeps the thread that owns the window for as long as a player drags or resizes it.
        if (call.contains("PollEvent") || call.contains("PumpEvents") || call.contains("WaitEvent")) {
            return "waiting for the window's messages (it is being moved or resized)";
        }
        if (!focused) {
            return "the window is not focused";
        }
        if (minimized) {
            return "the window is minimized";
        }
        if (compiled && (software || stallNs < QUIET_MIN_STALL_NS)) {
            return "shader compile work in this frame" + (software ? " (software renderer)" : ", shorter than 5 s");
        }
        if (quiet && software) {
            return "within 10 s of a world join or a resource reload, on a software renderer";
        }
        if (quiet && stallNs < QUIET_MIN_STALL_NS) {
            return "within 10 s of a world join or a resource reload, shorter than 5 s";
        }
        if (cpuNs < 0 || windowNs <= 0) {
            return "the render thread's CPU time is not known";
        }
        if (cpuNs > CPU_SHARE * windowNs) {
            return String.format(Locale.ROOT, "the render thread was busy on the CPU %.0f%% of the time (CPU work, not a GPU wait)",
                    100.0 * cpuNs / windowNs);
        }
        return null;
    }

    /** Software rasterisers: a stall there is the CPU, never a GPU hang worth remembering. */
    static boolean software(String renderer) {
        String r = renderer == null ? "" : renderer.toLowerCase(Locale.ROOT);
        return r.contains("llvmpipe") || r.contains("softpipe") || r.contains("lavapipe") || r.contains("swiftshader")
                || r.contains("swrast") || r.contains("software rasterizer") || r.contains("microsoft basic render");
    }

    /**
     * What is remembered per GPU and driver ({@code key}: GL renderer / GL version), in a properties file:
     * {@code key} the paths off for later launches, {@code key.why}, {@code key.launches} launches they have been off,
     * {@code key.strikes} sessions each not yet remembered path stepped aside in, {@code key.retry} paths tried again
     * this launch.
     */
    static final class Memory {
        static final int STRIKES = 2;
        static final int LAUNCHES = 3;
        final Properties p;
        final String key;

        Memory(Properties p, String key) {
            this.p = p;
            this.key = key;
        }

        /** A launch: the paths to keep off now. Updates the record; {@code log} gets one line per decision. */
        List<String> launch(boolean software, List<String> log) {
            List<String> off = new ArrayList<>();
            Set<String> retried = ids(".retry");
            if (!retried.isEmpty()) {
                p.remove(key + ".retry");
                log.add(String.join(", ", retried) + " ran a whole launch again without a GPU stall stepping it aside: on again");
            }
            Set<String> kept = ids("");
            if (kept.isEmpty()) {
                return off;
            }
            String why = p.getProperty(key + ".why", "a GPU stall");
            if (software) {
                forget();
                log.add("forgot " + String.join(", ", kept) + " (a software renderer never remembers GPU stalls)");
                return off;
            }
            int n = parse(p.getProperty(key + ".launches"), 0) + 1;
            if (n > LAUNCHES) {
                forget();
                p.setProperty(key + ".retry", String.join(",", kept));
                log.add("trying " + String.join(", ", kept) + " again once, after " + LAUNCHES + " launches off (" + why + ")");
                return off;
            }
            p.setProperty(key + ".launches", Integer.toString(n));
            off.addAll(kept);
            log.add(String.join(", ", kept) + " off: this GPU and driver stalled with it on before (" + why + "); launch " + n + " of "
                    + LAUNCHES + ", then it is tried again");
            return off;
        }

        /**
         * A path stepped aside this session after a GPU stall (once per path and session). Returns what is remembered:
         * nothing for a software renderer or a first session, the path for later launches after a second session, a
         * confirmed reset, or a stall during its retry launch.
         */
        String stall(String id, String why, boolean confirmedReset, boolean software) {
            if (software) {
                return "this session only (software renderer)";
            }
            Set<String> retry = ids(".retry");
            if (confirmedReset || retry.contains(id)) {
                retry.remove(id);
                put(".retry", retry);
                remember(id, why);
                return "remembered for later launches (" + (confirmedReset ? "a GPU reset: the driver reported one or held the render thread 10 s or more" : "it stalled again on its retry launch") + ")";
            }
            Map<String, Integer> strikes = strikes();
            int n = strikes.getOrDefault(id, 0) + 1;
            if (n >= STRIKES) {
                strikes.remove(id);
                putStrikes(strikes);
                remember(id, why);
                return "remembered for later launches (it stepped aside in " + n + " separate sessions)";
            }
            strikes.put(id, n);
            putStrikes(strikes);
            return "this session only (session " + n + " of " + STRIKES + " with a stall on it before it is remembered)";
        }

        private void remember(String id, String why) {
            Set<String> kept = ids("");
            kept.add(id);
            put("", kept);
            p.setProperty(key + ".why", why);
            p.setProperty(key + ".launches", "0");
        }

        private void forget() {
            p.remove(key);
            p.remove(key + ".why");
            p.remove(key + ".launches");
        }

        Set<String> ids(String suffix) {
            Set<String> out = new LinkedHashSet<>();
            for (String s : p.getProperty(key + suffix, "").split(",")) {
                if (!s.isBlank()) {
                    out.add(s.trim());
                }
            }
            return out;
        }

        private void put(String suffix, Set<String> ids) {
            if (ids.isEmpty()) {
                p.remove(key + suffix);
            } else {
                p.setProperty(key + suffix, String.join(",", ids));
            }
        }

        Map<String, Integer> strikes() {
            Map<String, Integer> out = new LinkedHashMap<>();
            for (String s : p.getProperty(key + ".strikes", "").split(",")) {
                int c = s.lastIndexOf(':');
                if (c > 0) {
                    out.put(s.substring(0, c).trim(), parse(s.substring(c + 1), 0));
                }
            }
            return out;
        }

        private void putStrikes(Map<String, Integer> strikes) {
            List<String> parts = new ArrayList<>();
            strikes.forEach((k, v) -> parts.add(k + ":" + v));
            if (parts.isEmpty()) {
                p.remove(key + ".strikes");
            } else {
                p.setProperty(key + ".strikes", String.join(",", parts));
            }
        }

        private static int parse(String s, int def) {
            try {
                return s == null ? def : Integer.parseInt(s.trim());
            } catch (NumberFormatException e) {
                return def;
            }
        }
    }
}
