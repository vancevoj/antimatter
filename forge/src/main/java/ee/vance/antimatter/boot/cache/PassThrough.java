package ee.vance.antimatter.boot.cache;

import cpw.mods.modlauncher.serviceapi.ILaunchPluginService;
import ee.vance.antimatter.core.Log;
import org.objectweb.asm.Type;
import org.spongepowered.asm.launch.IClassProcessor;
import org.spongepowered.asm.mixin.MixinEnvironment;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** On Forge 47 only a normal class load with no coremod, Mixin or launch plugin changes can skip the full transform. */
final class PassThrough {
    private static final byte[] ONLY_IN = "net/minecraftforge/api/distmarker/OnlyIn".getBytes(StandardCharsets.ISO_8859_1);
    private static final String RDC = "net.minecraftforge.fml.loading.RuntimeDistCleaner";

    private final Object store;
    private final MethodHandle needsTransforming;
    private final Object auditTrail;
    private final MethodHandle addReason;
    private final ILaunchPluginService[] others;
    private final boolean[] distCleaner;
    private final Object processorsLock;
    private final IClassProcessor tracker;
    private final Set<String> invalid;
    private final Object handler;
    private final long transformerOff;
    private volatile Snapshot snapshot;
    private volatile long nextTry;
    double frozenAt = -1;

    /** The final Mixin configuration: what may be transformed. */
    private record Snapshot(Set<String> exact, String[] packages, Map<String, ?> nestHosts) {
        boolean untouched(String name) {
            if (exact.contains(name) || nestHosts.containsKey(name)) {
                return false;
            }
            for (String p : packages) {
                if (name.startsWith(p)) {
                    return false;
                }
            }
            return true;
        }
    }

    private PassThrough(Object store, MethodHandle needsTransforming, Object auditTrail, MethodHandle addReason, ILaunchPluginService[] others,
            boolean[] distCleaner, Object processorsLock, IClassProcessor tracker, Set<String> invalid, Object handler) {
        this.store = store;
        this.needsTransforming = needsTransforming;
        this.auditTrail = auditTrail;
        this.addReason = addReason;
        this.others = others;
        this.distCleaner = distCleaner;
        this.processorsLock = processorsLock;
        this.tracker = tracker;
        this.invalid = invalid;
        this.handler = handler;
        try {
            this.transformerOff = Jvm.U.objectFieldOffset(Jvm.field(handler.getClass(), "transformer"));
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Reads ModLauncher's and Mixin's parts from the original transformer. Null (with a log line) when any differs from what this was proven against. */
    @SuppressWarnings("unchecked")
    static PassThrough create(Object classTransformer) throws Exception {
        ClassLoader cl = classTransformer.getClass().getClassLoader();
        Class<?> ct = Class.forName("cpw.mods.modlauncher.ClassTransformer", false, cl);
        Object store = Jvm.get(classTransformer, ct, "transformers");
        Object plugins = Jvm.get(classTransformer, ct, "pluginHandler");
        Object audit = Jvm.get(classTransformer, ct, "auditTrail");
        MethodHandle needs = Jvm.TRUSTED.findVirtual(store.getClass(), "needsTransforming", MethodType.methodType(boolean.class, String.class))
                .asType(MethodType.methodType(boolean.class, Object.class, String.class));
        MethodHandle reason = Jvm.TRUSTED.findVirtual(audit.getClass(), "addReason", MethodType.methodType(void.class, String.class, String.class))
                .asType(MethodType.methodType(void.class, Object.class, String.class, String.class));
        Map<String, ILaunchPluginService> map = (Map<String, ILaunchPluginService>) Jvm.get(plugins, plugins.getClass(), "plugins");
        ILaunchPluginService mixin = map.get("mixin");
        if (mixin == null || !mixin.getClass().getName().startsWith("org.spongepowered.asm.launch.MixinLaunchPlugin")) {
            Log.warn("Parallel class loading: Mixin's launch plugin is " + (mixin == null ? "missing" : mixin.getClass().getName()) + ", staying off");
            return null;
        }
        List<ILaunchPluginService> rest = new ArrayList<>();
        for (Map.Entry<String, ILaunchPluginService> e : map.entrySet()) {
            if (!e.getKey().equals("mixin")) {
                rest.add(e.getValue());
            }
        }
        ILaunchPluginService[] others = rest.toArray(new ILaunchPluginService[0]);
        boolean[] rdc = new boolean[others.length];
        for (int i = 0; i < others.length; i++) {
            rdc[i] = others[i].getClass().getName().equals(RDC);
        }
        Class<?> legacy = Class.forName("org.spongepowered.asm.launch.MixinLaunchPluginLegacy", false, mixin.getClass().getClassLoader());
        List<IClassProcessor> processors = (List<IClassProcessor>) Jvm.get(mixin, legacy, "processors");
        IClassProcessor tracker = null;
        Object handler = null;
        synchronized (processors) {
            if (processors.size() != 2) {
                Log.warn("Parallel class loading: Mixin has " + processors.size() + " class processors, not the 2 this was proven against; staying off");
                return null;
            }
            for (IClassProcessor p : processors) {
                switch (p.getClass().getName()) {
                    case "org.spongepowered.asm.service.modlauncher.ModLauncherClassTracker" -> tracker = p;
                    case "org.spongepowered.asm.service.modlauncher.MixinTransformationHandler" -> handler = p;
                    default -> {
                        Log.warn("Parallel class loading: unknown Mixin class processor " + p.getClass().getName() + ", staying off");
                        return null;
                    }
                }
            }
        }
        if (tracker == null || handler == null) {
            return null;
        }
        Set<String> invalid = (Set<String>) Jvm.get(tracker, tracker.getClass(), "invalidClasses");
        StringBuilder names = new StringBuilder();
        for (ILaunchPluginService p : others) {
            names.append(names.isEmpty() ? "" : ", ").append(p.name());
        }
        Log.info("Parallel class loading: launch plugins besides Mixin: " + names);
        return new PassThrough(store, needs, audit, reason, others, rdc, processors, tracker, invalid, handler);
    }

    /** Why a class took the full path, for /antimatter boot. */
    static final String[] CAUSES = {"", "other reason", "generated", "coremod", "Mixin not ready", "not final yet", "Mixin may change it", "invalid"};
    final java.util.concurrent.atomic.AtomicLongArray causes = new java.util.concurrent.atomic.AtomicLongArray(CAUSES.length);

    String causes() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < CAUSES.length; i++) {
            long n = causes.get(i);
            if (n > 0) {
                sb.append(sb.isEmpty() ? "" : ", ").append(CAUSES[i]).append(' ').append(n);
            }
        }
        return sb.isEmpty() ? "nothing" : sb.toString();
    }

    record Plan(Type type) {}

    Plan plan(byte[] in, String name, String reason) throws Throwable {
        int c = 0;
        // Forge 47 can consume transformation state during Mixin and frame reads.
        // These and every class claimed by another plugin stay in the loader.
        if (!"classloading".equals(reason) || in == null || in.length == 0) {
            c = 1;
        } else if (name.contains("$Anonymous$") || name.startsWith("org.spongepowered.asm.synthetic.")) {
            c = 2;
        } else if ((boolean) needsTransforming.invokeExact(store, name.replace('.', '/'))) {
            c = 3;
        } else {
            synchronized (invalid) {
                if (invalid.contains(name)) {
                    c = 7;
                }
            }
            if (c == 0) {
                Snapshot s = snapshot != null ? snapshot : tryFreeze();
                if (s == null) {
                    c = 5;
                } else if (!s.untouched(name)) {
                    c = 6;
                }
            }
        }
        if (c != 0) {
            causes.incrementAndGet(c);
            return null;
        }
        Type type = Type.getObjectType(name.replace('.', '/'));
        for (int i = 0; i < others.length; i++) {
            EnumSet<ILaunchPluginService.Phase> ph;
            try {
                ph = others[i].handlesClass(type, false, reason);
            } catch (Throwable t) {
                throw new PluginThrew(t);
            }
            if (ph == null || ph.isEmpty() || (distCleaner[i] && ph.equals(EnumSet.of(ILaunchPluginService.Phase.AFTER)) && !mentions(in, ONLY_IN))) {
                // Not handled, or FML's dist cleaner on a class that names no @OnlyIn: it returns without a change.
                continue;
            }
            return null;
        }
        return new Plan(type);
    }

    byte[] execute(Plan plan, byte[] in, String name, String reason, boolean book) throws Throwable {
        if (book) tracker.processClass(ILaunchPluginService.Phase.AFTER, null, plan.type, reason);
        addReason.invokeExact(auditTrail, name, reason);
        return in;
    }

    static final class PluginThrew extends RuntimeException {
        PluginThrew(Throwable cause) {
            super(cause.toString(), cause, false, false);
        }
    }

    boolean frozen() {
        return snapshot != null;
    }

    /** Takes Mixin's locks (in Mixin's own order) and reads the final configuration, once it is final. */
    @SuppressWarnings("unchecked")
    private Snapshot tryFreeze() throws Exception {
        long now = System.nanoTime();
        if (now < nextTry) {
            return null;
        }
        nextTry = now + 20_000_000L;
        if (MixinEnvironment.getCurrentEnvironment().getPhase() != MixinEnvironment.Phase.DEFAULT) {
            return null;
        }
        Object transformer = Jvm.U.getObject(handler, transformerOff);
        if (transformer == null || !transformer.getClass().getName().equals("org.spongepowered.asm.mixin.transformer.MixinTransformer")) {
            return null;
        }
        Class<?> tc = transformer.getClass();
        Object processor = Jvm.get(transformer, tc, "processor");
        Class<?> pc = processor.getClass();
        // Cheap unlocked hint first: nothing below may block a loading thread for long.
        if (Jvm.U.getInt(processor, Jvm.U.objectFieldOffset(Jvm.field(pc, "transformedCount"))) == 0) {
            return null;
        }
        synchronized (processorsLock) {
            synchronized (transformer) {
                synchronized (processor) {
                    if (snapshot != null) {
                        return snapshot;
                    }
                    List<Object> configs = (List<Object>) Jvm.get(processor, pc, "configs");
                    List<Object> pending = (List<Object>) Jvm.get(processor, pc, "pendingConfigs");
                    int count = Jvm.U.getInt(processor, Jvm.U.objectFieldOffset(Jvm.field(pc, "transformedCount")));
                    Object env = Jvm.get(processor, pc, "currentEnvironment");
                    if (!pending.isEmpty() || count == 0 || env != MixinEnvironment.getCurrentEnvironment()
                            || Jvm.getBoolean(processor, pc, "errorState") || Jvm.get(processor, pc, "hotSwapper") != null) {
                        return null;
                    }
                    Set<String> exact = new HashSet<>();
                    Set<String> packages = new HashSet<>();
                    Class<?> mc = Class.forName("org.spongepowered.asm.mixin.transformer.MixinConfig", false, tc.getClassLoader());
                    for (Object cfg : configs) {
                        Map<String, ?> mapping = (Map<String, ?>) Jvm.get(cfg, mc, "mixinMapping");
                        for (String target : mapping.keySet()) {
                            exact.add(target);
                            // Outer classes of a target can become nest hosts of the inner classes its mixins add.
                            for (int d = target.indexOf('$'); d > 0; d = target.indexOf('$', d + 1)) {
                                exact.add(target.substring(0, d));
                            }
                        }
                        String pkg = ((org.spongepowered.asm.mixin.extensibility.IMixinConfig) cfg).getMixinPackage();
                        if (pkg != null && !pkg.isEmpty()) {
                            packages.add(pkg);
                        }
                    }
                    Map<String, ?> nest = null;
                    Collection<Object> coprocessors = (Collection<Object>) Jvm.get(processor, pc, "coprocessors");
                    for (Object co : coprocessors) {
                        Class<?> cc = co.getClass();
                        switch (cc.getSimpleName()) {
                            case "MixinCoprocessorPassthrough" -> exact.addAll((Set<String>) Jvm.get(co, cc, "loadable"));
                            case "MixinCoprocessorSyntheticInner" -> exact.addAll((Set<String>) Jvm.get(co, cc, "syntheticInnerClasses"));
                            case "MixinCoprocessorAccessor" -> exact.addAll(((Map<String, ?>) Jvm.get(co, cc, "accessorMixins")).keySet());
                            case "MixinCoprocessorNestHost" -> {
                                Map<String, Object> m = (Map<String, Object>) Jvm.get(co, cc, "nestHosts");
                                ConcurrentHashMap<String, Object> c = new ConcurrentHashMap<>(m);
                                Jvm.put(co, cc, "nestHosts", c);
                                nest = c;
                            }
                            default -> {
                                Log.warn("Parallel class loading: unknown Mixin coprocessor " + cc.getName() + ", staying off");
                                throw new Disabled();
                            }
                        }
                    }
                    if (nest == null || coprocessors.size() != 4) {
                        Log.warn("Parallel class loading: Mixin's coprocessors are not the 4 this was proven against, staying off");
                        throw new Disabled();
                    }
                    Snapshot s = new Snapshot(Set.copyOf(exact), packages.toArray(new String[0]), nest);
                    String dump = System.getProperty("antimatter.boot.mixinTargetsDump");
                    if (dump != null) {
                        java.util.List<String> lines = new ArrayList<>(exact);
                        java.util.Collections.sort(lines);
                        java.nio.file.Files.write(java.nio.file.Path.of(dump), lines);
                    }
                    frozenAt = ee.vance.antimatter.boot.BootClock.now();
                    ee.vance.antimatter.boot.BootClock.mark("parallel.frozen");
                    Log.info(String.format("Parallel class loading: Mixin's configuration is final at %.2f s: %d names Mixin may change, %d mixin packages; every other class loads without its lock",
                            frozenAt, exact.size(), packages.size()));
                    snapshot = s;
                    Set<String> skip = s.exact();
                    Thread t = new Thread(() -> Prefetch.start(skip), "Antimatter prefetch start");
                    t.setDaemon(true);
                    t.start();
                    return s;
                }
            }
        }
    }

    /** Mixin differs from what this was proven against: the feature turns off. */
    static final class Disabled extends RuntimeException {
        Disabled() {
            super("Mixin differs from the shape this was proven against", null, false, false);
        }
    }

    static boolean mentions(byte[] b, byte[] f) {
        int n = b.length - f.length;
        byte first = f[0];
        outer:
        for (int i = 0; i <= n; i++) {
            if (b[i] != first) {
                continue;
            }
            for (int j = 1; j < f.length; j++) {
                if (b[i + j] != f[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
}
