package ee.vance.antimatter.install;

import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Opens the classes and members of the game that Antimatter uses directly. One rule per line, already in the names of the game it is for:
 * <pre>class | c, f or m | name | shape | +</pre> (+: a field or class that is no longer final).
 * Used by the build (to compile against) and on the player's PC (so no changed Minecraft code is ever shipped).
 */
public final class Rules {
    private final Map<String, Map<String, Boolean>> members = new HashMap<String, Map<String, Boolean>>();

    public Rules(List<String> lines) {
        for (String l : lines) {
            if (l.isEmpty()) continue;
            String[] p = l.split("\\|", -1);
            Map<String, Boolean> m = members.get(p[0]);
            if (m == null) members.put(p[0], m = new HashMap<String, Boolean>());
            m.put(p[1] + p[2] + p[3], p[4].equals("+"));
        }
    }

    private static int open(int access) {
        return access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED) | Opcodes.ACC_PUBLIC;
    }

    /** The changed class, or null when no rule is about it. */
    public byte[] apply(String name, byte[] in) {
        Map<String, Boolean> m = members.get(name);
        ClassReader r = new ClassReader(in);
        if (m == null && !mentions(r)) return null;
        ClassNode c = new ClassNode();
        r.accept(c, 0);
        boolean changed = m != null;
        for (InnerClassNode i : c.innerClasses) if (members.containsKey(i.name)) { i.access = open(i.access); changed = true; }
        if (!changed) return null;
        if (m != null) {
            c.access = open(c.access);
            if (Boolean.TRUE.equals(m.get("c"))) c.access &= ~Opcodes.ACC_FINAL;
            for (FieldNode f : c.fields) {
                Boolean free = m.get("f" + f.name + f.desc);
                if (free != null) f.access = open(f.access) & (free ? ~Opcodes.ACC_FINAL : -1);
            }
            Set<String> special = new HashSet<String>();
            for (MethodNode x : c.methods) if (m.containsKey("m" + x.name + x.desc) || x.name.equals("<init>") && m.containsKey("m<init>")) {
                if ((x.access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC)) == Opcodes.ACC_PRIVATE && !x.name.equals("<init>")) special.add(x.name + x.desc);
                x.access = open(x.access) & ~Opcodes.ACC_FINAL;
            }
            // a method that was private is still called directly by its own class
            if (!special.isEmpty()) for (MethodNode x : c.methods) for (AbstractInsnNode i = x.instructions.getFirst(); i != null; i = i.getNext()) if (i.getOpcode() == Opcodes.INVOKESPECIAL && special.contains(((MethodInsnNode) i).name + ((MethodInsnNode) i).desc) && ((MethodInsnNode) i).owner.equals(c.name)) ((MethodInsnNode) i).setOpcode(Opcodes.INVOKEVIRTUAL);
        }
        ClassWriter w = new ClassWriter(0);
        c.accept(w);
        return w.toByteArray();
    }

    /** Whether the class lists one of the opened ones as an inner class. */
    private boolean mentions(ClassReader r) {
        final boolean[] yes = new boolean[1];
        r.accept(new ClassVisitor(Opcodes.ASM5) {
            @Override public void visitInnerClass(String n, String o, String i, int a) { yes[0] |= members.containsKey(n); }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return yes[0];
    }

    /** RULES IN.jar OUT.jar */
    public static void main(String[] a) throws IOException {
        Rules r = new Rules(Files.readAllLines(Paths.get(a[0])));
        ZipFile z = new ZipFile(a[1]);
        ZipOutputStream o = new ZipOutputStream(Files.newOutputStream(Paths.get(a[2])));
        for (ZipEntry e : Collections.list(z.entries())) {
            byte[] b = Jars.bytes(z.getInputStream(e));
            if (e.getName().endsWith(".class")) { byte[] n = r.apply(e.getName().substring(0, e.getName().length() - 6), b); if (n != null) b = n; }
            o.putNextEntry(new ZipEntry(e.getName()));
            o.write(b);
            o.closeEntry();
        }
        o.close();
        z.close();
    }
}
