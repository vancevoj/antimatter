package ee.vance.antimatter.boot.cache;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * The one hook in ModLauncher's class transformer (see {@link TransformerHook}) and what sits behind it, in order:
 * the lock-free pass-through for untouched classes ({@code boot.parallel}), the transformed class cache
 * ({@code boot.classcache}), then the full transform.
 *
 * <p>Lab switches (never in normal play): {@code -Dantimatter.boot.parallelVerify=true} runs the full transform also
 * for every class the pass-through accepted and counts any class whose bytes differ (the proof that it returns what
 * the serial path returns, class by class); {@code -Dantimatter.boot.digestLog=<file>} writes the SHA-256 of every
 * class's final bytes at exit, to compare whole launches.
 */
public final class TransformFront implements Function<Object[], Object> {
    private static TransformFront instance;

    private volatile PassThrough pass;
    private volatile ClassCache cache;
    private final boolean verify = Boolean.getBoolean("antimatter.boot.parallelVerify");
    private final String digestLog = System.getProperty("antimatter.boot.digestLog");
    private final Map<String, String> digests = digestLog != null ? new ConcurrentHashMap<>() : null;
    private final ThreadLocal<Boolean> guard = ThreadLocal.withInitial(() -> false);
    private final ThreadLocal<ArrayDeque<Predicted>> predicted = ThreadLocal.withInitial(ArrayDeque::new);

    final AtomicLong passed = new AtomicLong();
    final AtomicLong local = new AtomicLong();
    final AtomicLong full = new AtomicLong();
    final AtomicLong verifiedSame = new AtomicLong();
    final AtomicLong verifiedDiff = new AtomicLong();
    final AtomicLong passNanos = new AtomicLong();
    private final List<String> diffs = Collections.synchronizedList(new ArrayList<>());
    private String state = "";

    private TransformFront() {
    }

    public static TransformFront get() {
        return instance;
    }

    /** From the mixin config plugin's onLoad, before game classes load. */
    public static synchronized void install() {
        if (instance != null) {
            return;
        }
        boolean wantPass = Feature.BOOT_PARALLEL.on();
        // The prefetch needs the pass-through's view of Mixin's final configuration.
        boolean lab = Boolean.getBoolean("antimatter.boot.parallelVerify") || System.getProperty("antimatter.boot.digestLog") != null;
        boolean wantCache = ClassCache.wanted();
        if (!wantPass && !wantCache && !lab) {
            return;
        }
        TransformFront f = new TransformFront();
        try {
            // Everything the hook runs outside its guard must be loaded before the hook is in place.
            for (String c : new String[] {"Prefetch", "PassThrough", "PassThrough$Plan", "PassThrough$Snapshot", "PassThrough$Disabled", "TransformFront$Predicted"}) {
                Class.forName("ee.vance.antimatter.boot.cache." + c, true, TransformFront.class.getClassLoader());
            }
            Object front = TransformerHook.install(f);
            if (front == null) {
                f.state = "off: ModLauncher's transformer is not the expected one";
                return;
            }
            instance = f;
            if (wantPass) {
                try {
                    f.pass = PassThrough.create(front);
                    f.state = f.pass == null ? "off: Mixin or ModLauncher differ from what this was proven against" : "waiting for Mixin's final configuration";
                } catch (Throwable t) {
                    Guard.fail(Feature.BOOT_PARALLEL, t);
                    f.state = "off after a failure";
                }
            } else {
                f.state = "off by setting";
            }
            if (wantCache) {
                f.cache = ClassCache.create();
            }
            if (f.digests != null) {
                ee.vance.antimatter.early.AtExit.add("digest log", f::writeDigests);
            }
            if (f.verify) {
                Log.info("Parallel class loading: verify mode, every passed class is also transformed in full and compared");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_PARALLEL, t);
        }
    }

    static void detach(ClassCache c) {
        TransformFront f = instance;
        if (f != null && f.cache == c) {
            f.cache = null;
        }
    }

    @Override
    public Object apply(Object[] a) {
        if (guard.get()) {
            return null;
        }
        byte[] in = (byte[]) a[0];
        String name = (String) a[1];
        String reason = (String) a[2];
        if (a[3] == null) {
            if ("classloading".equals(reason)) {
                guard.set(true);
                try {
                    Prefetch.record(name);
                } finally {
                    guard.set(false);
                }
            }
            PassThrough p = pass;
            if (p != null && in != null) {
                byte[] mine = null;
                long t0 = System.nanoTime();
                try {
                    PassThrough.Plan plan;
                    guard.set(true);
                    try {
                        plan = p.plan(in, name, reason);
                    } finally {
                        guard.set(false);
                    }
                    // The plugins may load classes: those loads come through here again, as in the full path.
                    if (plan != null) {
                        mine = p.execute(plan, in, name, reason, !verify);
                        (plan.untouched() ? passed : local).incrementAndGet();
                    }
                } catch (PassThrough.PluginThrew pt) {
                    // The full path would throw exactly this from the same plugin call.
                    TransformFront.<RuntimeException>sneaky(pt.getCause());
                } catch (PassThrough.Disabled d) {
                    pass = null;
                    state = "off: " + d.getMessage();
                    Guard.disable(Feature.BOOT_PARALLEL, d.getMessage());
                } catch (Throwable t) {
                    pass = null;
                    state = "off after a failure";
                    Guard.fail(Feature.BOOT_PARALLEL, t);
                }
                passNanos.addAndGet(System.nanoTime() - t0);
                if (mine != null) {
                    if (verify) {
                        predicted.get().addLast(new Predicted(name, mine));
                    } else {
                        digest(name, reason, mine);
                        return mine;
                    }
                }
            }
            full.incrementAndGet();
            ClassCache c = cache;
            if (c != null) {
                guard.set(true);
                try {
                    Object r = c.apply(a);
                    if (r instanceof byte[] b) {
                        digest(name, reason, b);
                        return r;
                    }
                } finally {
                    guard.set(false);
                }
            }
            return null;
        }
        guard.set(true);
        try {
            byte[] out = (byte[]) a[3];
            if (verify) {
                byte[] mine = popPredicted(name);
                if (mine != null) {
                    if (Arrays.equals(out, mine)) {
                        verifiedSame.incrementAndGet();
                    } else {
                        verifiedDiff.incrementAndGet();
                        if (diffs.size() < 40) {
                            diffs.add(name + " (" + reason + ")");
                            Log.warn("Parallel class loading verify: " + name + " (" + reason + "): the lock-free result differs from the full transform's");
                        }
                    }
                }
            }
            ClassCache c = cache;
            if (c != null) {
                c.apply(a);
            }
            digest(name, reason, out);
            return null;
        } finally {
            guard.set(false);
        }
    }

    private record Predicted(String name, byte[] bytes) {
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void sneaky(Throwable t) throws T {
        throw (T) t;
    }

    private byte[] popPredicted(String name) {
        ArrayDeque<Predicted> s = predicted.get();
        while (!s.isEmpty()) {
            Predicted p = s.pollLast();
            if (p.name.equals(name)) {
                return p.bytes;
            }
        }
        return null;
    }

    private void digest(String name, String reason, byte[] b) {
        if (digests == null || !"classloading".equals(reason) || b == null) {
            return;
        }
        try {
            digests.put(name, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)));
        } catch (Exception ignored) {
        }
    }

    private void writeDigests() {
        try {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : new TreeMap<>(digests).entrySet()) {
                sb.append(e.getKey()).append(' ').append(e.getValue()).append('\n');
            }
            Files.writeString(Path.of(digestLog), sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Log.warn("digest log: " + e);
        }
    }

    public List<String> report() {
        List<String> out = new ArrayList<>();
        PassThrough p = pass;
        String st = p != null && p.frozen() ? String.format("on since %.2f s", p.frozenAt) : state;
        out.add(String.format("Parallel class loading: %s; class reads without Mixin's lock: %d unchanged (no parse), %d transformed by other plugins; %d through the full transform; %.0f ms spent in total",
                st, passed.get(), local.get(), full.get(), passNanos.get() / 1e6));
        if (p != null) {
            out.add("  full transform because: " + p.causes());
        }
        if (verify) {
            out.add(String.format("  verify: %d lock-free results also transformed in full: %d identical, %d different%s", verifiedSame.get() + verifiedDiff.get(),
                    verifiedSame.get(), verifiedDiff.get(), diffs.isEmpty() ? "" : " " + diffs));
        }
        ClassCache c = cache;
        if (c != null) {
            out.add(c.report());
        }
        return out;
    }
}
