import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.Stream;

/**
 * Build tool: Move SHIM_CLASSES_DIR IN_DIR OUT_DIR [text files to change in place...]
 * The shared source names loader types like net.neoforged.bus.api.Event. This edition brings small look-alikes of its
 * own for them; here they get Antimatter's own package, so nothing pretends to be NeoForge.
 */
public final class Move {
    static final String TO = "ee/vance/antimatter/plain/loader/";
    static final Set<String> OURS = new HashSet<>();
    static final Pattern NAME = Pattern.compile("net([./])neoforged\\1[\\w./$]+");

    static String type(String n) { return n.startsWith("net/neoforged/") && OURS.contains(n) ? TO + n.substring(14) : n; }

    static String text(String s) {
        if (!s.contains("neoforged")) return s;
        Matcher m = NAME.matcher(s);
        StringBuilder b = new StringBuilder();
        while (m.find()) {
            String n = m.group(), slashed = n.replace('.', '/'), moved = type(slashed);
            m.appendReplacement(b, Matcher.quoteReplacement(moved.equals(slashed) ? n : n.indexOf('/') < 0 ? moved.replace('/', '.') : moved));
        }
        return m.appendTail(b).toString();
    }

    static Object value(Object v) { return v instanceof String s ? text(s) : v; }

    static AnnotationVisitor strings(AnnotationVisitor a) {
        return a == null ? null : new AnnotationVisitor(Opcodes.ASM9, a) {
            @Override public void visit(String n, Object v) { super.visit(n, value(v)); }
            @Override public AnnotationVisitor visitAnnotation(String n, String d) { return strings(super.visitAnnotation(n, d)); }
            @Override public AnnotationVisitor visitArray(String n) { return strings(super.visitArray(n)); }
        };
    }

    public static void main(String[] a) throws Exception {
        Path shim = Path.of(a[0]), in = Path.of(a[1]), out = Path.of(a[2]);
        try (Stream<Path> s = Files.walk(shim)) { s.filter(p -> p.toString().endsWith(".class")).forEach(p -> { String n = shim.relativize(p).toString().replace('\\', '/'); if (n.startsWith("net/neoforged/")) OURS.add(n.substring(0, n.length() - 6)); }); }
        Remapper names = new Remapper(Opcodes.ASM9) { @Override public String map(String n) { return type(n); } @Override public Object mapValue(Object v) { return v instanceof String s ? text(s) : super.mapValue(v); } };
        List<Path> all;
        try (Stream<Path> s = Files.walk(in)) { all = s.filter(p -> p.toString().endsWith(".class")).toList(); }
        for (Path p : all) {
            String n = in.relativize(p).toString().replace('\\', '/');
            byte[] b = Files.readAllBytes(p);
            ClassWriter w = new ClassWriter(0);
            new ClassReader(b).accept(new ClassRemapper(Opcodes.ASM9, new ClassVisitor(Opcodes.ASM9, w) {
                @Override public AnnotationVisitor visitAnnotation(String d, boolean v) { return strings(super.visitAnnotation(d, v)); }
                @Override public FieldVisitor visitField(int x, String m, String d, String g, Object v) {
                    return new FieldVisitor(Opcodes.ASM9, super.visitField(x, m, d, g, value(v))) { @Override public AnnotationVisitor visitAnnotation(String e, boolean r) { return strings(super.visitAnnotation(e, r)); } };
                }
                @Override public MethodVisitor visitMethod(int x, String m, String d, String g, String[] e) {
                    return new MethodVisitor(Opcodes.ASM9, super.visitMethod(x, m, d, g, e)) {
                        @Override public AnnotationVisitor visitAnnotation(String y, boolean r) { return strings(super.visitAnnotation(y, r)); }
                        @Override public AnnotationVisitor visitParameterAnnotation(int i, String y, boolean r) { return strings(super.visitParameterAnnotation(i, y, r)); }
                        @Override public void visitLdcInsn(Object v) { super.visitLdcInsn(value(v)); }
                    };
                }
            }, names) { }, 0);
            Path t = out.resolve(type(n.substring(0, n.length() - 6)) + ".class");
            Files.createDirectories(t.getParent());
            Files.write(t, w.toByteArray());
        }
        for (int i = 3; i < a.length; i++) Files.writeString(Path.of(a[i]), text(Files.readString(Path.of(a[i]))));
        System.out.println("moved " + OURS.size() + " look-alikes to " + TO.replace('/', '.') + "*");
    }
}
