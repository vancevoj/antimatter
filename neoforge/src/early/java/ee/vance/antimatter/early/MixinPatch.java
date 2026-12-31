package ee.vance.antimatter.early;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;

/**
 * Two changes to Mixin's own code, made before Mixin loads the classes involved (the first code a mods-folder jar
 * runs is FML's graphics bootstrap, before ModLauncher starts its transformation services). Each class is read from
 * Mixin's own jar, changed with ASM and defined into Mixin's loader and package, so the loader finds it already
 * loaded when Mixin first asks for it. A class that is already loaded, or that does not have the expected shape, is
 * left alone (Mixin then runs exactly as shipped).
 *
 * <ol>
 * <li>{@code boot.mixinFast}: {@code Bytecode.getOpcodeName(int)} scans {@code Opcodes}' fields by reflection on every
 * call, and Mixin calls it for every instruction of every mixin method it applies (activity names for error
 * messages): 6.3% of all startup CPU on the 174-mod pack. The answer per opcode is memoized: the first call computes
 * it with the original code, later calls return the same string.</li>
 * <li>{@code boot.mixinFixed}: Mixin names its session and its synthetic inner classes with random UUIDs, so every
 * class it touches differs byte for byte between two launches of the same pack, which defeats any cache keyed by
 * class bytes (JDK class data sharing, the AOT cache, the transformed class cache). The session id becomes a
 * constant and an inner class's id a hash of its original name and target. Mixin only needs both unique within one
 * JVM, which they stay.</li>
 * </ol>
 */
public final class MixinPatch {
    static final String UTIL = "org/spongepowered/asm/util/";
    static final String XFORM = "org/spongepowered/asm/mixin/transformer/";
    static final String NAMES = UTIL + "AntimatterOpcodeNames";
    static final String IDS = XFORM + "AntimatterIds";

    private static final List<String> STATUS = new ArrayList<>();
    private static volatile boolean fastApplied;

    private MixinPatch() {
    }

    /** What happened, for /antimatter boot. */
    public static synchronized List<String> status() {
        return List.copyOf(STATUS);
    }

    public static boolean fastApplied() {
        return fastApplied;
    }

    private static synchronized void note(String s) {
        STATUS.add(s);
        Instant.log("Mixin patch: " + s);
    }

    static void apply() {
        boolean fast = EarlySettings.on("boot.mixinFast", true);
        boolean fixed = EarlySettings.on("boot.mixinFixed", true);
        if (!fast && !fixed) {
            note("off by setting");
            return;
        }
        try {
            MethodHandles.Lookup trusted = EarlySettings.trusted();
            ClassLoader from = MixinPatch.class.getClassLoader();
            MethodHandle findLoaded = trusted.findVirtual(ClassLoader.class, "findLoadedClass", MethodType.methodType(Class.class, String.class));
            if (fast) {
                Class<?> anchor = anchor(from, UTIL, "Counter", "Quantifier", "Constants");
                if (anchor == null) {
                    note("opcode names: Mixin not found");
                } else if (findLoaded.invoke(anchor.getClassLoader(), (UTIL + "Bytecode").replace('/', '.')) != null) {
                    note("opcode names: Bytecode already loaded, left as shipped");
                } else {
                    byte[] patched = patchBytecode(read(anchor, UTIL + "Bytecode"));
                    if (patched == null) {
                        note("opcode names: Bytecode has another shape, left as shipped");
                    } else {
                        MethodHandles.Lookup in = MethodHandles.privateLookupIn(anchor, trusted);
                        in.defineClass(opcodeNamesHelper());
                        in.defineClass(patched);
                        fastApplied = true;
                        note("opcode names memoized");
                    }
                }
            }
            if (fixed) {
                Class<?> anchor = anchor(from, XFORM, "Config", "MixinConfig");
                if (anchor == null) {
                    note("fixed ids: Mixin not found");
                } else if (findLoaded.invoke(anchor.getClassLoader(), (XFORM + "MixinProcessor").replace('/', '.')) != null
                        || findLoaded.invoke(anchor.getClassLoader(), (XFORM + "InnerClassGenerator").replace('/', '.')) != null) {
                    note("fixed ids: Mixin's processor already loaded, left as shipped");
                } else {
                    byte[] proc = patchRandom(read(anchor, XFORM + "MixinProcessor"), "<init>", null, false);
                    byte[] inner = patchRandom(read(anchor, XFORM + "InnerClassGenerator"), "getUniqueReference",
                            "(Ljava/lang/String;L" + XFORM + "ClassInfo;)Ljava/lang/String;", true);
                    if (proc == null || inner == null) {
                        note("fixed ids: Mixin has another shape, left as shipped");
                    } else {
                        MethodHandles.Lookup in = MethodHandles.privateLookupIn(anchor, trusted);
                        in.defineClass(idsHelper());
                        in.defineClass(proc);
                        in.defineClass(inner);
                        note("session and inner class ids fixed");
                    }
                }
            }
        } catch (Throwable t) {
            note("failed, Mixin runs as shipped: " + t);
        }
    }

    private static Class<?> anchor(ClassLoader from, String pkg, String... names) {
        for (String n : names) {
            try {
                return Class.forName((pkg + n).replace('/', '.'), false, from);
            } catch (Throwable ignored) {
                // next
            }
        }
        return null;
    }

    private static byte[] read(Class<?> anchor, String internal) throws Exception {
        try (InputStream in = anchor.getModule().getResourceAsStream(internal + ".class")) {
            if (in != null) {
                return in.readAllBytes();
            }
        }
        try (InputStream in = anchor.getClassLoader().getResourceAsStream(internal + ".class")) {
            if (in == null) {
                throw new IllegalStateException("no bytes for " + internal);
            }
            return in.readAllBytes();
        }
    }

    // ------------------------------------------------------------------ opcode names

    /** Renames getOpcodeName(I) to am$opcodeName0 and adds a getOpcodeName(I) that asks the memo table. */
    static byte[] patchBytecode(byte[] in) {
        ClassNode cn = new ClassNode();
        new ClassReader(in).accept(cn, 0);
        MethodNode target = null;
        for (MethodNode m : cn.methods) {
            if (m.name.equals("getOpcodeName") && m.desc.equals("(I)Ljava/lang/String;") && (m.access & Opcodes.ACC_STATIC) != 0) {
                target = m;
            }
            if (m.name.equals("am$opcodeName0")) {
                return null;
            }
        }
        if (target == null) {
            return null;
        }
        target.name = "am$opcodeName0";
        target.access = Opcodes.ACC_STATIC | Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC;
        MethodNode m = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "getOpcodeName", "(I)Ljava/lang/String;", null, null);
        m.instructions.add(new VarInsnNode(Opcodes.ILOAD, 0));
        m.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, NAMES, "get", "(I)Ljava/lang/String;", false));
        m.instructions.add(new InsnNode(Opcodes.ARETURN));
        m.maxStack = 1;
        m.maxLocals = 1;
        cn.methods.add(m);
        ClassWriter cw = new ClassWriter(0);
        cn.accept(cw);
        return cw.toByteArray();
    }

    /**
     * {@code public static String get(int op)}: for 0 to 255 the first answer of {@code Bytecode.am$opcodeName0} is
     * kept in a table (a racing second computation stores the same string); everything else goes to the original.
     * {@code off} (set by the mod's self-test on any difference) sends every call to the original.
     */
    static byte[] opcodeNamesHelper() {
        ClassWriter cw = frames();
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, NAMES, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_VOLATILE, "off", "Z", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "T", "[Ljava/lang/String;", null, null).visitEnd();
        MethodVisitor ci = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        ci.visitCode();
        ci.visitIntInsn(Opcodes.SIPUSH, 256);
        ci.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/String");
        ci.visitFieldInsn(Opcodes.PUTSTATIC, NAMES, "T", "[Ljava/lang/String;");
        ci.visitInsn(Opcodes.RETURN);
        ci.visitMaxs(0, 0);
        ci.visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "get", "(I)Ljava/lang/String;", null, null);
        mv.visitCode();
        Label slow = new Label();
        mv.visitFieldInsn(Opcodes.GETSTATIC, NAMES, "off", "Z");
        mv.visitJumpInsn(Opcodes.IFNE, slow);
        mv.visitVarInsn(Opcodes.ILOAD, 0);
        mv.visitJumpInsn(Opcodes.IFLT, slow);
        mv.visitVarInsn(Opcodes.ILOAD, 0);
        mv.visitIntInsn(Opcodes.SIPUSH, 256);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, slow);
        mv.visitFieldInsn(Opcodes.GETSTATIC, NAMES, "T", "[Ljava/lang/String;");
        mv.visitVarInsn(Opcodes.ILOAD, 0);
        mv.visitInsn(Opcodes.AALOAD);
        mv.visitVarInsn(Opcodes.ASTORE, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        Label have = new Label();
        mv.visitJumpInsn(Opcodes.IFNONNULL, have);
        mv.visitVarInsn(Opcodes.ILOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, UTIL + "Bytecode", "am$opcodeName0", "(I)Ljava/lang/String;", false);
        mv.visitVarInsn(Opcodes.ASTORE, 1);
        mv.visitFieldInsn(Opcodes.GETSTATIC, NAMES, "T", "[Ljava/lang/String;");
        mv.visitVarInsn(Opcodes.ILOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.AASTORE);
        mv.visitLabel(have);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitLabel(slow);
        mv.visitVarInsn(Opcodes.ILOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, UTIL + "Bytecode", "am$opcodeName0", "(I)Ljava/lang/String;", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // ------------------------------------------------------------------ fixed ids

    /**
     * Replaces the single {@code UUID.randomUUID()} call in {@code method}: with {@code AntimatterIds.session()}, or,
     * when {@code byArgs}, with {@code AntimatterIds.inner(arg0, arg1)} (same stack effect, no new branches, so the
     * stack map frames stay valid). Null when the method does not have exactly one such call.
     */
    static byte[] patchRandom(byte[] in, String method, String desc, boolean byArgs) {
        ClassNode cn = new ClassNode();
        new ClassReader(in).accept(cn, 0);
        List<MethodInsnNode> calls = new ArrayList<>();
        MethodNode owner = null;
        for (MethodNode m : cn.methods) {
            if (!m.name.equals(method) || (desc != null && !m.desc.equals(desc))) {
                continue;
            }
            for (AbstractInsnNode i : m.instructions) {
                if (i instanceof MethodInsnNode mi && mi.getOpcode() == Opcodes.INVOKESTATIC && mi.owner.equals("java/util/UUID")
                        && mi.name.equals("randomUUID")) {
                    calls.add(mi);
                    owner = m;
                }
            }
        }
        if (calls.size() != 1) {
            return null;
        }
        MethodInsnNode call = calls.get(0);
        if (byArgs) {
            // The first argument (original name) is dead by the call (the compiler's frames mark it Top there), so it
            // is handed over at method entry; the second (target) is still live at the call.
            InsnList entry = new InsnList();
            entry.add(new VarInsnNode(Opcodes.ALOAD, 0));
            entry.add(new MethodInsnNode(Opcodes.INVOKESTATIC, IDS, "enter", "(Ljava/lang/String;)V", false));
            owner.instructions.insert(entry);
            owner.instructions.insertBefore(call, new VarInsnNode(Opcodes.ALOAD, 1));
            call.owner = IDS;
            call.name = "inner";
            call.desc = "(Ljava/lang/Object;)Ljava/util/UUID;";
            owner.maxStack += 1;
        } else {
            call.owner = IDS;
            call.name = "session";
        }
        ClassWriter cw = new ClassWriter(0);
        cn.accept(cw);
        return cw.toByteArray();
    }

    /**
     * {@code session()}: a constant UUID. {@code enter(original)} then {@code inner(target)}: a name UUID of
     * "original|target"; Mixin asks
     * once per (mixin inner class, target) pair and the original name includes the mixin, so names stay unique.
     */
    static byte[] idsHelper() {
        ClassWriter cw = frames();
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, IDS, null, "java/lang/Object", null);
        MethodVisitor s = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "session", "()Ljava/util/UUID;", null, null);
        s.visitCode();
        s.visitLdcInsn("antimatter fixed mixin session 1");
        utf8(s);
        s.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/UUID", "nameUUIDFromBytes", "([B)Ljava/util/UUID;", false);
        s.visitInsn(Opcodes.ARETURN);
        s.visitMaxs(0, 0);
        s.visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "ORIGINAL", "Ljava/lang/ThreadLocal;", null, null).visitEnd();
        MethodVisitor ci = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        ci.visitCode();
        ci.visitTypeInsn(Opcodes.NEW, "java/lang/ThreadLocal");
        ci.visitInsn(Opcodes.DUP);
        ci.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/ThreadLocal", "<init>", "()V", false);
        ci.visitFieldInsn(Opcodes.PUTSTATIC, IDS, "ORIGINAL", "Ljava/lang/ThreadLocal;");
        ci.visitInsn(Opcodes.RETURN);
        ci.visitMaxs(0, 0);
        ci.visitEnd();
        MethodVisitor e = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "enter", "(Ljava/lang/String;)V", null, null);
        e.visitCode();
        e.visitFieldInsn(Opcodes.GETSTATIC, IDS, "ORIGINAL", "Ljava/lang/ThreadLocal;");
        e.visitVarInsn(Opcodes.ALOAD, 0);
        e.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/ThreadLocal", "set", "(Ljava/lang/Object;)V", false);
        e.visitInsn(Opcodes.RETURN);
        e.visitMaxs(0, 0);
        e.visitEnd();
        MethodVisitor m = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "inner", "(Ljava/lang/Object;)Ljava/util/UUID;", null, null);
        m.visitCode();
        m.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
        m.visitInsn(Opcodes.DUP);
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "()V", false);
        m.visitFieldInsn(Opcodes.GETSTATIC, IDS, "ORIGINAL", "Ljava/lang/ThreadLocal;");
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/ThreadLocal", "get", "()Ljava/lang/Object;", false);
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/String", "valueOf", "(Ljava/lang/Object;)Ljava/lang/String;", false);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
        m.visitLdcInsn("|");
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/String", "valueOf", "(Ljava/lang/Object;)Ljava/lang/String;", false);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;", false);
        utf8(m);
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/UUID", "nameUUIDFromBytes", "([B)Ljava/util/UUID;", false);
        m.visitInsn(Opcodes.ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void utf8(MethodVisitor mv) {
        mv.visitFieldInsn(Opcodes.GETSTATIC, "java/nio/charset/StandardCharsets", "UTF_8", "Ljava/nio/charset/Charset;");
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "getBytes", "(Ljava/nio/charset/Charset;)[B", false);
    }

    private static ClassWriter frames() {
        return new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String a, String b) {
                return "java/lang/Object";
            }
        };
    }
}
