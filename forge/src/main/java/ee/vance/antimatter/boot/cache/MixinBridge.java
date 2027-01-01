package ee.vance.antimatter.boot.cache;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.ClassInfo;

import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/** What the class cache needs from Mixin's internals, through the trusted lookup. */
final class MixinBridge {
    private Object transformer;
    private Object processor;
    private Class<?> processorClass;
    private MethodHandle addMethod;
    private MethodHandle addInterface;
    private MethodHandle memberName;
    private MethodHandle memberDesc;
    private final Map<Class<?>, Boolean> pluginEffects = new ConcurrentHashMap<>();

    private void init() throws Exception {
        if (processor != null) {
            return;
        }
        Object t = MixinEnvironment.getCurrentEnvironment().getActiveTransformer();
        if (t == null) {
            throw new NotReady();
        }
        transformer = t;
        Class<?> tc = transformer.getClass();
        processor = Jvm.get(transformer, tc, "processor");
        processorClass = processor.getClass();
        addMethod = Jvm.TRUSTED.findVirtual(ClassInfo.class, "addMethod", MethodType.methodType(void.class, MethodNode.class));
        addInterface = Jvm.TRUSTED.findVirtual(ClassInfo.class, "addInterface", MethodType.methodType(void.class, String.class));
        Class<?> member = Class.forName("org.spongepowered.asm.mixin.transformer.ClassInfo$Member", false, ClassInfo.class.getClassLoader());
        memberName = Jvm.TRUSTED.findVirtual(member, "getName", MethodType.methodType(String.class));
        memberDesc = Jvm.TRUSTED.findVirtual(member, "getDesc", MethodType.methodType(String.class));
    }

    /** Mixin has no active transformer yet. */
    static final class NotReady extends Exception {
        NotReady() {
            super(null, null, false, false);
        }
    }

    @SuppressWarnings("unchecked")
    boolean allConfigsPrepared() throws Exception {
        try {
            init();
        } catch (NotReady e) {
            return false;
        }
        List<Object> configs = (List<Object>) Jvm.get(processor, processorClass, "configs");
        List<Object> pending = (List<Object>) Jvm.get(processor, processorClass, "pendingConfigs");
        return !configs.isEmpty() && pending.isEmpty() && Mixins.getUnvisitedCount() == 0;
    }

    String sessionId() throws Exception {
        init();
        return (String) Jvm.get(processor, processorClass, "sessionId");
    }

    /** Every config's final target to mixins mapping: the outcome of every shouldApplyMixin answer. */
    @SuppressWarnings("unchecked")
    String decisionDigest() throws Exception {
        init();
        List<Object> configs = (List<Object>) Jvm.get(processor, processorClass, "configs");
        TreeMap<String, TreeMap<String, List<String>>> all = new TreeMap<>();
        for (Object cfg : configs) {
            String name = ((org.spongepowered.asm.mixin.extensibility.IMixinConfig) cfg).getName();
            Map<String, List<Object>> mapping = (Map<String, List<Object>>) Jvm.get(cfg, cfg.getClass(), "mixinMapping");
            TreeMap<String, List<String>> m = new TreeMap<>();
            for (Map.Entry<String, List<Object>> e : mapping.entrySet()) {
                List<String> mixins = new ArrayList<>();
                for (Object mi : e.getValue()) {
                    mixins.add(((IMixinInfo) mi).getClassName());
                }
                mixins.sort(null);
                m.put(e.getKey(), mixins);
            }
            all.put(name, m);
        }
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(all.toString().getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(md.digest());
    }

    /**
     * Tells Mixin's class metadata about the members a served class got from its mixins, as applying them would have,
     * so mixins applied later to subclasses (shadows, overrides, interface checks) see the same hierarchy.
     */
    @SuppressWarnings("unchecked")
    void announce(String name, byte[] bytes) throws Throwable {
        init();
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        synchronized (transformer) {
            ClassInfo info = ClassInfo.forName(node.name);
            if (info == null) {
                return;
            }
            for (MethodNode m : node.methods) {
                if (info.findMethod(m.name, m.desc, ClassInfo.INCLUDE_ALL) == null) {
                    addMethod.invoke(info, m);
                }
            }
            for (String i : node.interfaces) {
                if (!info.getInterfaces().contains(i)) {
                    addInterface.invoke(info, i);
                }
            }
            Set<Object> fields = (Set<Object>) Jvm.get(info, ClassInfo.class, "fields");
            Set<String> have = new HashSet<>();
            for (Object f : fields) {
                have.add((String) memberName.invoke(f) + (String) memberDesc.invoke(f));
            }
            for (FieldNode f : node.fields) {
                if (!have.contains(f.name + f.desc)) {
                    fields.add(info.new Field(f, true));
                }
            }
        }
    }

    /** True when a mixin config plugin for this class does real work in preApply or postApply. */
    boolean hasSideEffects(String className) {
        Set<IMixinInfo> mixins;
        try {
            mixins = Mixins.getMixinsForClass(className);
        } catch (Throwable t) {
            return true;
        }
        for (IMixinInfo mi : mixins) {
            IMixinConfigPlugin p;
            try {
                p = mi.getConfig().getPlugin();
            } catch (Throwable t) {
                return true;
            }
            if (p != null && pluginEffects.computeIfAbsent(p.getClass(), MixinBridge::nonTrivialApply)) {
                return true;
            }
        }
        return false;
    }

    private static boolean nonTrivialApply(Class<?> plugin) {
        for (Class<?> c = plugin; c != null && c != Object.class; c = c.getSuperclass()) {
            try (InputStream in = c.getClassLoader().getResourceAsStream(c.getName().replace('.', '/') + ".class")) {
                if (in == null) {
                    return true;
                }
                ClassNode cn = new ClassNode();
                new ClassReader(in.readAllBytes()).accept(cn, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                for (MethodNode m : cn.methods) {
                    if ((m.name.equals("preApply") || m.name.equals("postApply")) && (m.access & Opcodes.ACC_ABSTRACT) == 0) {
                        for (AbstractInsnNode insn : m.instructions) {
                            if (insn.getOpcode() >= 0 && insn.getOpcode() != Opcodes.RETURN) {
                                return true;
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                return true;
            }
        }
        return false;
    }

    /** Byte equality after swapping the session id Mixin wrote into the stored bytes for the current one. */
    static boolean sameModuloSession(byte[] stored, String storedSession, byte[] live, String liveSession) {
        if (java.util.Arrays.equals(stored, live)) {
            return true;
        }
        if (stored.length != live.length) {
            return false;
        }
        return java.util.Arrays.equals(toSession(stored, storedSession, liveSession), live);
    }

    /**
     * Rewrites the names Mixin derives from its random per-launch session id (the full id in {@code @MixinMerged},
     * {@code md<last 6 hex>} and {@code fd<last 6 hex>} in unique member names, which other classes can call) to the
     * current session's.
     * Served bytes are then exactly what this launch would have produced, and stay consistent with classes this
     * launch transforms live. Same length, so the constant pool layout does not change.
     */
    static byte[] toSession(byte[] b, String from, String to) {
        if (from.isEmpty() || to.isEmpty() || from.equals(to) || from.length() != to.length()) {
            return b;
        }
        byte[] s = b.clone();
        replace(s, from, to);
        String f6 = from.substring(from.length() - 6);
        String t6 = to.substring(to.length() - 6);
        // MethodMapper formats: "md%s$...", "%2$s_$md$%1$s$...", "fd%s$..." (methods, conformed names, fields).
        replace(s, "md$" + f6, "md$" + t6);
        replace(s, "md" + f6, "md" + t6);
        replace(s, "fd" + f6, "fd" + t6);
        return s;
    }

    private static void replace(byte[] b, String from, String to) {
        byte[] f = from.getBytes(StandardCharsets.ISO_8859_1);
        byte[] t = to.getBytes(StandardCharsets.ISO_8859_1);
        outer:
        for (int i = 0; i + f.length <= b.length; i++) {
            for (int j = 0; j < f.length; j++) {
                if (b[i + j] != f[j]) {
                    continue outer;
                }
            }
            System.arraycopy(t, 0, b, i, t.length);
            i += f.length - 1;
        }
    }

    static String hex(byte[] b) {
        return HexFormat.of().formatHex(b);
    }
}
