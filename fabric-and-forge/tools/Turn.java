import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.*;

/**
 * Build tool: Turn TABLE.txt CLASSES_DIR [text files] : our classes go from a library's types to the game's own ones (the other way round than
 * {@code swap} in plain/tool/Rename, for a loader's game, whose types other mods use too).
 * TABLE: {@code swap library game helper} (what was called on the library's class is a static method of the helper, the object first, {@code make}
 * for a constructor, a field by a method of its name) and {@code class library ours} (a class of ours with the same methods). Names in texts follow.
 * {@code method name description new}: a method we add to game classes, where a few of them have one of that name already, which the loader calls differently.
 * Turn --check HELPERS_DIR CLASSES_DIR : every call to a helper has its method.
 */
public final class Turn {
    static final Map<String, String> TO = new LinkedHashMap<>(), HELP = new HashMap<>(), METHODS = new HashMap<>();
    static Pattern text;

    static String turn(String s) {
        Matcher m = text.matcher(s);
        if (!m.find()) return s;
        return m.replaceAll(r -> { String n = r.group(); return Matcher.quoteReplacement(n.indexOf('/') < 0 ? TO.get(n.replace('.', '/')).replace('/', '.') : TO.get(n)); });
    }

    static final Remapper MAP = new Remapper() {
        @Override public String map(String c) { return TO.get(c); }
        @Override public String mapMethodName(String owner, String name, String desc) { return METHODS.getOrDefault(name + desc, name); }
    };

    static AnnotationVisitor texts(AnnotationVisitor to) {
        return to == null ? null : new AnnotationVisitor(Opcodes.ASM9, to) {
            @Override public void visit(String n, Object v) { super.visit(n, v instanceof String s ? turn(s) : v); }
            @Override public AnnotationVisitor visitAnnotation(String n, String d) { return texts(super.visitAnnotation(n, d)); }
            @Override public AnnotationVisitor visitArray(String n) { return texts(super.visitArray(n)); }
        };
    }

    static MethodVisitor calls(MethodVisitor to) {
        return new MethodVisitor(Opcodes.ASM9, to) {
            boolean made;

            @Override public AnnotationVisitor visitAnnotation(String d, boolean v) { return texts(super.visitAnnotation(d, v)); }
            @Override public AnnotationVisitor visitParameterAnnotation(int i, String d, boolean v) { return texts(super.visitParameterAnnotation(i, d, v)); }
            @Override public void visitLdcInsn(Object v) { super.visitLdcInsn(v instanceof String s ? turn(s) : v); }

            @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                String helper = HELP.get(owner);
                if (helper == null) super.visitMethodInsn(op, owner, name, desc, itf);
                else if (name.equals("<init>")) {   // the two references to the object that was not made yet are still below the arguments
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, helper, "make", desc.substring(0, desc.length() - 1) + "L" + owner + ";", false);
                    super.visitInsn(Opcodes.DUP_X2);
                    super.visitInsn(Opcodes.POP);
                    super.visitInsn(Opcodes.POP2);
                    made = true;
                } else super.visitMethodInsn(Opcodes.INVOKESTATIC, helper, name, op == Opcodes.INVOKESTATIC ? desc : "(L" + owner + ";" + desc.substring(1), false);
            }

            @Override public void visitFieldInsn(int op, String owner, String name, String desc) {
                String helper = HELP.get(owner);
                if (helper == null) super.visitFieldInsn(op, owner, name, desc);
                else if (op == Opcodes.GETSTATIC) super.visitFieldInsn(op, helper, name, desc);
                else super.visitMethodInsn(Opcodes.INVOKESTATIC, helper, name, op == Opcodes.GETFIELD ? "(L" + owner + ";)" + desc : "(L" + owner + ";" + desc + ")V", false);
            }

            @Override public void visitInvokeDynamicInsn(String name, String desc, Handle boot, Object... args) {
                Object[] a = args.clone();
                for (int i = 0; i < a.length; i++) {
                    if (a[i] instanceof String s) a[i] = turn(s);
                    if (!(a[i] instanceof Handle h) || !HELP.containsKey(h.getOwner())) continue;
                    String helper = HELP.get(h.getOwner()), self = "L" + h.getOwner() + ";", d = h.getDesc();
                    a[i] = switch (h.getTag()) {
                        case Opcodes.H_INVOKESTATIC -> new Handle(Opcodes.H_INVOKESTATIC, helper, h.getName(), d, false);
                        case Opcodes.H_NEWINVOKESPECIAL -> new Handle(Opcodes.H_INVOKESTATIC, helper, "make", d.substring(0, d.length() - 1) + self, false);
                        default -> new Handle(Opcodes.H_INVOKESTATIC, helper, h.getName(), "(" + self + d.substring(1), false);
                    };
                }
                super.visitInvokeDynamicInsn(name, desc, boot, a);
            }

            @Override public void visitMaxs(int stack, int locals) { super.visitMaxs(made ? stack + 2 : stack, locals); }
        };
    }

    static List<Path> classes(String dir) throws Exception {
        try (Stream<Path> s = Files.walk(Path.of(dir))) { return s.filter(p -> p.toString().endsWith(".class")).toList(); }
    }

    public static void main(String[] a) throws Exception {
        if (a[0].equals("--check")) { check(a[1], a[2]); return; }
        for (String l : Files.readAllLines(Path.of(a[0]))) {
            String[] p = l.strip().split("\\s+");
            if (l.isBlank() || l.startsWith("#")) continue;
            if (p[0].equals("method")) { METHODS.put(p[1] + p[2], p[3]); continue; }
            TO.put(p[1], p[2]);
            if (p[0].equals("swap")) HELP.put(p[2], p[3]);
        }
        // a description has an L before the name: look at the name alone
        text = Pattern.compile("(?:(?<=L)|(?<![\\w/.]))(?:" + TO.keySet().stream().sorted(Comparator.comparing(String::length).reversed()).map(n -> Pattern.quote(n) + "|" + Pattern.quote(n.replace('/', '.'))).collect(Collectors.joining("|")) + ")(?![\\w$])");
        int n = 0;
        for (Path p : classes(a[1])) {
            byte[] in = Files.readAllBytes(p);
            String all = new String(in, java.nio.charset.StandardCharsets.ISO_8859_1);
            if (!all.contains("joml") && METHODS.keySet().stream().noneMatch(m -> all.contains(m.substring(0, m.indexOf('('))))) continue;
            ClassWriter w = new ClassWriter(0);
            new ClassReader(in).accept(new ClassRemapper(new ClassVisitor(Opcodes.ASM9, w) {
                @Override public AnnotationVisitor visitAnnotation(String d, boolean v) { return texts(super.visitAnnotation(d, v)); }
                @Override public FieldVisitor visitField(int x, String f, String d, String s, Object v) {
                    return new FieldVisitor(Opcodes.ASM9, super.visitField(x, f, d, s, v instanceof String t ? turn(t) : v)) {
                        @Override public AnnotationVisitor visitAnnotation(String e, boolean y) { return texts(super.visitAnnotation(e, y)); }
                    };
                }
                @Override public MethodVisitor visitMethod(int x, String m, String d, String s, String[] e) { return calls(super.visitMethod(x, m, d, s, e)); }
            }, MAP), 0);
            byte[] out = w.toByteArray();
            String left = new String(out, java.nio.charset.StandardCharsets.ISO_8859_1);
            Matcher m = Pattern.compile("org[/.]joml[/.]\\w+").matcher(left);
            if (m.find()) throw new IllegalStateException(p + " still names " + m.group());
            Files.write(p, out);
            n++;
        }
        for (int i = 2; i < a.length; i++) { Path p = Path.of(a[i]); Files.writeString(p, Files.readAllLines(p).stream().map(Turn::turn).collect(Collectors.joining("\n")) + "\n"); }
        System.out.println(n + " classes turned to the game's own types");
    }

    static void check(String helpers, String dir) throws Exception {
        Map<String, Set<String>> have = new HashMap<>();
        for (Path p : classes(helpers)) {
            ClassReader r = new ClassReader(Files.readAllBytes(p));
            Set<String> s = have.computeIfAbsent(r.getClassName(), k -> new HashSet<>());
            r.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int x, String m, String d, String g, String[] e) { s.add(m + d); return null; }
                @Override public FieldVisitor visitField(int x, String f, String d, String g, Object v) { s.add(f + " " + d); return null; }
            }, 0);
        }
        Map<String, Set<String>> bad = new TreeMap<>();
        for (Path p : classes(dir)) {
            ClassReader r = new ClassReader(Files.readAllBytes(p));
            r.accept(new ClassVisitor(Opcodes.ASM9) {
                void ask(String owner, String what) { Set<String> s = have.get(owner); if (s != null && !s.contains(what)) bad.computeIfAbsent(owner.substring(owner.lastIndexOf('/') + 1) + "." + what, k -> new TreeSet<>()).add(r.getClassName().substring(r.getClassName().lastIndexOf('/') + 1)); }
                @Override public MethodVisitor visitMethod(int x, String m, String d, String g, String[] e) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitMethodInsn(int op, String o, String n, String t, boolean i) { ask(o, n + t); }
                        @Override public void visitFieldInsn(int op, String o, String n, String t) { ask(o, n + " " + t); }
                        @Override public void visitInvokeDynamicInsn(String n, String t, Handle b, Object... q) { for (Object z : q) if (z instanceof Handle h) ask(h.getOwner(), h.getName() + h.getDesc()); }
                    };
                }
            }, 0);
        }
        bad.forEach((k, v) -> System.out.println("no helper for " + k + "   " + v));
        if (!bad.isEmpty()) System.exit(1);
        System.out.println("every call to the maths helpers has its method");
    }
}
