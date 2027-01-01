package ee.vance.antimatter.install;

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
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.List;

import java.util.Properties;
import java.nio.file.Files;
import java.nio.file.Path;

/** The standalone patcher loads Mixin once in its own process. No loader classes are changed in the game. */
final class BakeMixin {
    private static final String UTIL = "org/spongepowered/asm/util/";
    private static final String NAMES = UTIL + "AntimatterOpcodeNames";
    private BakeMixin() {}

    private static Properties file() {
        Properties settings = new Properties();
        Path config = Path.of("config", "antimatter.properties");
        if (Files.isRegularFile(config)) {
            try (var in = Files.newInputStream(config)) {
                settings.load(in);
            } catch (Exception ignored) {
                // A partial config should never prevent a clean installation.
            }
        }
        return settings;
    }

    private static boolean on(String key, boolean def) {
        if (Boolean.getBoolean("antimatter.safe") || "true".equalsIgnoreCase(System.getenv("ANTIMATTER_SAFE"))) {
            return false;
        }
        String v = get(key);
        if (v != null && (v.trim().equalsIgnoreCase("true") || v.trim().equalsIgnoreCase("false"))) {
            return Boolean.parseBoolean(v.trim());
        }
        return def;
    }

    private static String get(String key) {
        String v = System.getProperty("antimatter." + key);
        for (String kv : System.getProperty("antimatter.set", "").split(",")) {
            int eq = kv.indexOf('=');
            if (eq > 0 && kv.substring(0, eq).trim().equals(key)) {
                v = kv.substring(eq + 1).trim();
            }
        }
        if (v == null) {
            v = file().getProperty(key);
        }
        return v;
    }

    static void prepare() {
        if (on("boot.mixinFast", true)) {
            try {
                Class<?> base = anchor(BakeMixin.class.getClassLoader(), UTIL, "Counter", "Quantifier", "Constants");
                if (base != null) {
                    byte[] changed = patchBytecode(read(base, UTIL + "Bytecode"));
                    if (changed != null) {
                        var local = MethodHandles.privateLookupIn(base, MethodHandles.lookup());
                        Class<?> table = local.defineClass(opcodeNamesHelper());
                        Class<?> bytecode = local.defineClass(changed);
                        table.getField("off").setBoolean(null, true);
                        var lookup = java.lang.invoke.MethodType.methodType(String.class, int.class);
                        var plain = local.findStatic(bytecode, "am$opcodeName0", lookup);
                        var memo = local.findStatic(bytecode, "getOpcodeName", lookup);
                        table.getField("off").setBoolean(null, false);
                        boolean good = false;
                        try {
                            for (int pass = 0; pass < 2; pass++) {
                                for (int i = -2; i <= 300; i++) {
                                    if (!((String) plain.invokeExact(i)).equals((String) memo.invokeExact(i))) return;
                                }
                            }
                            good = true;
                            System.out.println("All Mixin opcode names matched in two passes.");
                        } finally {
                            if (!good) table.getField("off").setBoolean(null, true);
                        }
                    }
                }
            } catch (Throwable unsupported) {
                System.out.println("Using the original Mixin opcode lookup: " + unsupported);
            }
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

    private static ClassWriter frames() {
        return new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String a, String b) {
                return "java/lang/Object";
            }
        };
    }
}
