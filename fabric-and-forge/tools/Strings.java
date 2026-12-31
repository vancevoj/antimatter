import org.objectweb.asm.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.Stream;

/**
 * Build tool: Strings NAMES.tiny CLASSES_DIR TABLE_OUT
 * Class names in text become the running game's; lookups of members by name go through platform.Names, which gets a
 * table with just the members our code can ask for.
 */
public final class Strings {
    static final String HELP = "ee/vance/antimatter/platform/Names";
    static final String HERE = "ee/vance/antimatter/platform/Here";
    static final Map<String, String> CLASSES = new HashMap<>();
    /** owner -> "f name" or "m name" -> running names */
    static final Map<String, Map<String, Set<String>>> MEMBERS = new HashMap<>();
    static final Pattern CLASS = Pattern.compile("(?:net([./])minecraft|com([./])mojang)[\\w./$]+");
    static final Set<String> ASKED = new TreeSet<>();
    static int texts, lookups;

    static String text(String s) {
        if (!s.contains("minecraft") && !s.contains("mojang")) return s;
        Matcher m = CLASS.matcher(s);
        StringBuilder b = new StringBuilder();
        boolean any = false;
        while (m.find()) {
            String n = m.group(), slashed = n.replace('.', '/'), rest = "";
            // "net.minecraft.Foo.bar": the class is the longest part that is one
            while (!CLASSES.containsKey(slashed) && slashed.lastIndexOf('/') > 0) { int i = Math.max(slashed.lastIndexOf('/'), slashed.lastIndexOf('$')); rest = n.substring(i); slashed = slashed.substring(0, i); }
            String to = CLASSES.get(slashed);
            if (to == null) { m.appendReplacement(b, Matcher.quoteReplacement(n)); continue; }
            any |= !to.equals(slashed);
            m.appendReplacement(b, Matcher.quoteReplacement((n.indexOf('/') < 0 ? to.replace('/', '.') : to) + rest));
        }
        if (!any) return s;
        texts++;
        return m.appendTail(b).toString();
    }

    static boolean looksUp(String o, String m) {
        return o.equals("java/lang/Class") && Set.of("getDeclaredField", "getField", "getDeclaredMethod", "getMethod").contains(m)
                || o.equals("java/lang/invoke/MethodHandles$Lookup") && m.startsWith("find") && !m.equals("findClass") && !m.equals("findConstructor");
    }

    public static void main(String[] a) throws Exception {
        String now = null;
        for (String l : Files.readAllLines(Path.of(a[0]))) {
            String[] p = l.split("\t", -1);
            if (p[0].equals("c")) { now = p[1]; CLASSES.put(p[1], p[2]); }
            else if (l.startsWith("\t")) MEMBERS.computeIfAbsent(now, k -> new HashMap<>()).computeIfAbsent(p[1] + " " + p[3], k -> new TreeSet<>()).add(p[4]);
        }
        List<Path> all;
        try (Stream<Path> s = Files.walk(Path.of(a[1]))) { all = s.filter(p -> p.toString().endsWith(".class")).toList(); }
        // a text is a name to look up when its class looks up by name, or gives texts to a class that does (memory/Internals)
        Set<String> askers = new HashSet<>();
        for (Path p : all) {
            ClassReader r = new ClassReader(Files.readAllBytes(p));
            r.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int x, String n, String d, String s, String[] e) {
                    return new MethodVisitor(Opcodes.ASM9) { @Override public void visitMethodInsn(int op, String o, String m, String t, boolean f) { if (looksUp(o, m)) askers.add(r.getClassName()); } };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        for (Path p : all) {
            if (p.endsWith("ee/vance/antimatter/install/Shape.class")) continue; // works on Mojang's names (platform/Reshape)
            byte[] in = Files.readAllBytes(p);
            Set<String> words = new HashSet<>();
            boolean[] asks = {false};
            ClassReader r = new ClassReader(in);
            ClassWriter w = new ClassWriter(0);
            boolean self = r.getClassName().startsWith(HELP);
            r.accept(new ClassVisitor(Opcodes.ASM9, w) {
                @Override public AnnotationVisitor visitAnnotation(String d, boolean v) {
                    AnnotationVisitor o = super.visitAnnotation(d, v);
                    if (!d.equals("Lorg/spongepowered/asm/mixin/Mixin;")) return o;
                    return new AnnotationVisitor(Opcodes.ASM9, o) {
                        @Override public AnnotationVisitor visitArray(String n) {
                            // the renaming tool knows class names in text only with dots
                            return !n.equals("targets") ? super.visitArray(n) : new AnnotationVisitor(Opcodes.ASM9, super.visitArray(n)) { @Override public void visit(String k, Object t) { super.visit(k, ((String) t).replace('/', '.')); } };
                        }
                    };
                }
                @Override public FieldVisitor visitField(int x, String n, String d, String s, Object v) { if (v instanceof String t) { words.add(t); v = text(t); } return super.visitField(x, n, d, s, v); }
                @Override public MethodVisitor visitMethod(int x, String n, String d, String s, String[] e) {
                    return new MethodVisitor(Opcodes.ASM9, super.visitMethod(x, n, d, s, e)) {
                        @Override public void visitLdcInsn(Object v) {
                            if (!(v instanceof String t)) { super.visitLdcInsn(v); return; }
                            words.add(t);
                            String now = text(t);
                            super.visitLdcInsn(now);
                            if (!now.equals(t)) super.visitMethodInsn(Opcodes.INVOKESTATIC, HERE, "names", "(Ljava/lang/String;)Ljava/lang/String;", false); // a developer's game has other names again
                        }
                        @Override public void visitInvokeDynamicInsn(String m, String e, Handle h, Object... q) { for (int i = 0; i < q.length; i++) if (q[i] instanceof String t) q[i] = text(t); super.visitInvokeDynamicInsn(m, e, h, q); }
                        @Override public void visitMethodInsn(int op, String o, String m, String e, boolean f) {
                            if (askers.contains(o) && e.contains("Ljava/lang/String;")) asks[0] = true;
                            if (o.equals(HELP) || o.endsWith("ForeignPatches") || o.endsWith("ForeignMixins") || o.endsWith("fx/Foreign")) asks[0] = true;
                            if (!self && looksUp(o, m)) {
                                asks[0] = true;
                                lookups++;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, HELP, m, "(L" + o + ";" + e.substring(1), false);
                                return;
                            }
                            super.visitMethodInsn(op, o, m, e, f);
                        }
                    };
                }
            }, 0);
            if (asks[0]) ASKED.addAll(words);
            Files.write(p, w.toByteArray());
        }
        ASKED.removeIf(s -> !s.matches("[A-Za-z_$][\\w$]*"));
        int n = 0;
        try (PrintWriter o = new PrintWriter(Files.newBufferedWriter(Path.of(a[2])))) {
            for (var e : new TreeMap<>(MEMBERS).entrySet()) for (var m : new TreeMap<>(e.getValue()).entrySet()) {
                String name = m.getKey().substring(2);
                if (!ASKED.contains(name) || m.getValue().equals(Set.of(name))) continue;
                o.println(CLASSES.get(e.getKey()) + " " + m.getKey() + " " + String.join(" ", m.getValue()));
                n++;
            }
        }
        System.out.println(texts + " texts with class names, " + lookups + " lookups by name, table with " + n + " members for " + ASKED.size() + " words");
    }
}
