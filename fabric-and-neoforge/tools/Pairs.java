import org.objectweb.asm.*;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.*;

import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Build tool: Pairs CLASSES|list NAMED.jar RUNNING.jar [NAMED2.jar RUNNING2.jar] OUT.txt : the same classes in two namings, read side by side.
 * "c named running" for every class they mention, "m owner name desc running" for every member.  Pairs pick OUT.jar IN.jar class... : a jar of just these classes.
 */
public final class Pairs {
    static final TreeSet<String> OUT = new TreeSet<>();

    static ClassNode read(ZipFile z, String n) throws Exception {
        ClassNode c = new ClassNode();
        try (var in = z.getInputStream(z.getEntry(n + ".class"))) { new ClassReader(in.readAllBytes()).accept(c, ClassReader.SKIP_FRAMES); }
        return c;
    }

    /** Every class of a descriptor or type, in order. */
    static List<String> types(String d) {
        List<String> l = new ArrayList<>();
        var m = java.util.regex.Pattern.compile("L([^;<]+)").matcher(d);
        while (m.find()) l.add(m.group(1));
        return l;
    }

    static void cls(String a, String b) { if (!a.equals(b)) OUT.add("c " + a + " " + b); }
    static void desc(String a, String b) { var x = types(a); var y = types(b); if (x.size() != y.size()) throw new IllegalStateException(a + " " + b); for (int i = 0; i < x.size(); i++) cls(x.get(i), y.get(i)); }
    static void type(String a, String b) { if (a.startsWith("[")) desc(a, b); else cls(a, b); }
    static void member(String o, String n, String d, String o2, String n2, String d2) { type(o, o2); desc(d, d2); if (!n.equals(n2)) OUT.add("m " + o + " " + n + " " + d + " " + n2); }

    static void value(Object a, Object b) {
        if (a instanceof Type t) desc(t.getDescriptor(), ((Type) b).getDescriptor());
        if (a instanceof Handle h) { Handle k = (Handle) b; member(h.getOwner(), h.getName(), h.getDesc(), k.getOwner(), k.getName(), k.getDesc()); }
    }

    /** Labels and line numbers may differ. */
    static AbstractInsnNode real(AbstractInsnNode n) { while (n != null && n.getOpcode() < 0) n = n.getNext(); return n; }

    static void both(ClassNode a, ClassNode b) {
        cls(a.name, b.name); type(a.superName, b.superName);
        for (int i = 0; i < a.interfaces.size(); i++) cls(a.interfaces.get(i), b.interfaces.get(i));
        for (int i = 0; i < a.innerClasses.size(); i++) cls(a.innerClasses.get(i).name, b.innerClasses.get(i).name);
        for (int i = 0; i < a.fields.size(); i++) { FieldNode x = a.fields.get(i), y = b.fields.get(i); member(a.name, x.name, x.desc, b.name, y.name, y.desc); }
        for (int i = 0; i < a.methods.size(); i++) {
            MethodNode x = a.methods.get(i), y = b.methods.get(i);
            member(a.name, x.name, x.desc, b.name, y.name, y.desc);
            AbstractInsnNode p = real(x.instructions.getFirst()), q = real(y.instructions.getFirst());
            for (; p != null; p = real(p.getNext()), q = real(q.getNext())) {
                if (q == null || p.getOpcode() != q.getOpcode()) throw new IllegalStateException(a.name + "." + x.name);
                if (p instanceof MethodInsnNode m) { MethodInsnNode n = (MethodInsnNode) q; member(m.owner, m.name, m.desc, n.owner, n.name, n.desc); }
                else if (p instanceof FieldInsnNode m) { FieldInsnNode n = (FieldInsnNode) q; member(m.owner, m.name, m.desc, n.owner, n.name, n.desc); }
                else if (p instanceof TypeInsnNode m) type(m.desc, ((TypeInsnNode) q).desc);
                else if (p instanceof LdcInsnNode m) value(m.cst, ((LdcInsnNode) q).cst);
                else if (p instanceof InvokeDynamicInsnNode m) {
                    InvokeDynamicInsnNode n = (InvokeDynamicInsnNode) q; desc(m.desc, n.desc);
                    if (!m.name.equals(n.name)) OUT.add("m * " + m.name + " " + m.desc + " " + n.name);
                    for (int j = 0; j < m.bsmArgs.length; j++) value(m.bsmArgs[j], n.bsmArgs[j]);
                }
            }
        }
    }

    public static void main(String[] a) throws Exception {
        if (a[0].equals("pick")) {
            try (ZipFile z = new ZipFile(a[2]); ZipOutputStream o = new ZipOutputStream(Files.newOutputStream(Path.of(a[1])))) {
                for (int i = 3; i < a.length; i++) { o.putNextEntry(new ZipEntry(a[i] + ".class")); o.write(z.getInputStream(z.getEntry(a[i] + ".class")).readAllBytes()); }
            }
            return;
        }
        Map<String, String> names = new HashMap<>();
        for (String l : Files.readAllLines(Path.of(a[0]))) { String[] p = l.split("\t", -1); if (p[0].equals("c")) names.put(p[1], p[2]); }
        for (int i = 1; i + 1 < a.length - 1; i += 2) try (ZipFile x = new ZipFile(a[i]); ZipFile y = new ZipFile(a[i + 1])) {
            for (var e : Collections.list(x.entries())) { String n = e.getName().substring(0, e.getName().length() - 6); both(read(x, n), read(y, names.getOrDefault(n, n))); }
        }
        Files.write(Path.of(a[a.length - 1]), OUT);
        System.out.println("reshaping table: " + OUT.size() + " names");
    }
}
