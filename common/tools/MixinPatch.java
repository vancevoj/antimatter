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

import java.util.*;
import java.util.zip.*;
import java.nio.file.*;
import java.io.*;

/** Prepare only the copy bundled here. No code is added to another loader or its libraries. */
public final class MixinPatch {
    static final String UTIL = "org/spongepowered/asm/util/";
    static final String XFORM = "org/spongepowered/asm/mixin/transformer/";
    static final String NAMES = UTIL + "AntimatterOpcodeNames";
    static final String IDS = XFORM + "AntimatterIds";

    private static final String FEATURE="rip/antimatter/core/Feature";

    public static void main(String[] args) throws IOException {
        try (ZipFile source=new ZipFile(args[0]);
                ZipOutputStream out=new ZipOutputStream(Files.newOutputStream(Paths.get(args[1])))) {
            for (ZipEntry entry:Collections.list(source.entries())) {
                if (entry.isDirectory()) continue;
                String name=entry.getName();
                byte[] bytes;
                try (InputStream stream=source.getInputStream(entry)) { bytes=stream.readAllBytes(); }
                switch (name) {
                    case UTIL+"Bytecode.class" -> bytes=patchBytecode(bytes);
                    case XFORM+"MixinProcessor.class" -> bytes=patchRandom(bytes,"<init>",null);
                    case XFORM+"InnerClassGenerator.class" -> bytes=patchInner(bytes);
                }
                if (bytes==null) throw new IOException("Bundled Mixin has changed: "+name);
                write(out,name,bytes);
            }
            write(out,NAMES+".class",opcodeNamesHelper());
            write(out,IDS+".class",idsHelper());
        }
    }

    // Mixin revisions differ in the descriptor of the inner-class naming method.
    // Its generated names need only be unique in this dedicated transformer.
    private static byte[] patchInner(byte[] bytes) {
        ClassNode type=new ClassNode();
        new ClassReader(bytes).accept(type,0);
        for (MethodNode method:type.methods) {
            for (AbstractInsnNode insn:method.instructions) {
                if (insn instanceof MethodInsnNode call && call.getOpcode()==Opcodes.INVOKESTATIC
                        && call.owner.equals("java/util/UUID") && call.name.equals("randomUUID")) {
                    call.owner="rip/antimatter/install/PatchNames";
                    call.name="next";
                }
            }
        }
        ClassWriter out=new ClassWriter(0);
        type.accept(out);
        return out.toByteArray();
    }

    private static void write(ZipOutputStream out,String name,byte[] data) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(data);
        out.closeEntry();
    }

    private static void flag(MethodVisitor mv,String field) {
        mv.visitFieldInsn(Opcodes.GETSTATIC, FEATURE, field, "L"+FEATURE+";");
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, FEATURE, "on", "()Z", false);
    }

    private static void randomUnlessFixed(MethodVisitor mv) {
        Label fixed=new Label();
        flag(mv,"BOOT_MIXIN_FIXED");
        mv.visitJumpInsn(Opcodes.IFNE,fixed);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC,"java/util/UUID","randomUUID","()Ljava/util/UUID;",false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitLabel(fixed);
    }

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
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, NAMES, null, "java/lang/Object", null);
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
        flag(mv,"BOOT_MIXIN_FAST");
        mv.visitJumpInsn(Opcodes.IFEQ,slow);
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

    static byte[] patchRandom(byte[] in, String method, String desc) {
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
        call.owner = IDS;
        call.name = "session";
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
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, IDS, null, "java/lang/Object", null);
        MethodVisitor s = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "session", "()Ljava/util/UUID;", null, null);
        s.visitCode();
        randomUnlessFixed(s);
        s.visitLdcInsn("antimatter fixed mixin session 1");
        utf8(s);
        s.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/UUID", "nameUUIDFromBytes", "([B)Ljava/util/UUID;", false);
        s.visitInsn(Opcodes.ARETURN);
        s.visitMaxs(0, 0);
        s.visitEnd();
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
