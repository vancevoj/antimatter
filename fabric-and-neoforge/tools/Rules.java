import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/** Build tool: Rules NAMES.tiny RULES.txt MINECRAFT.jar CLASSES_OUT RULES_OUT LIST_OUT [more,classes ORIGINAL.jar] : one patch per class the rules change, and the rules in running names. */
public final class Rules {
    public static void main(String[] a) throws Exception {
        if (a[0].equals("direct")) { direct(Path.of(a[1]), Set.of(a[2].split(",")), a[3]); return; } // for an add-on: direct CLASSES more,classes ORIGINAL.jar
        Map<String, String> classes = new HashMap<>();
        Map<String, Map<String, Set<String>>> members = new HashMap<>();
        Map<String, String> exact = new HashMap<>();
        String now = null;
        for (String l : Files.readAllLines(Path.of(a[0]))) {
            String[] p = l.split("\t", -1);
            if (p[0].equals("c")) { now = p[1]; classes.put(p[1], p[2]); }
            else if (l.startsWith("\t")) {
                exact.put(now + " " + p[3] + " " + p[2], p[4]);
                members.computeIfAbsent(now, k -> new HashMap<>()).computeIfAbsent(p[3], k -> new TreeSet<>()).add(p[4]);
            }
        }
        Set<String> targets = new LinkedHashSet<>();
        StringBuilder rules = new StringBuilder();
        for (String l : Files.readAllLines(Path.of(a[1]))) {
            String[] p = l.strip().split("\\s+");
            if (l.isBlank() || l.startsWith("#")) continue;
            targets.add(p[1]);
            List<String> out = new ArrayList<>(List.of(p[0], classes.getOrDefault(p[1], p[1])));
            if (p[0].equals("after")) p[2] = exact.getOrDefault(p[1] + " " + p[2] + " " + p[3], p[2]);
            for (int i = 2; i < p.length; i++) {
                if (p[0].equals("open") && !p[i].equals("*")) {
                    String plus = p[i].startsWith("+") ? "+" : "", n = p[i].substring(plus.length());
                    for (String r : members.getOrDefault(p[1], Map.of()).getOrDefault(n, Set.of(n))) out.add(plus + r);
                } else {
                    Matcher m = Pattern.compile("L([^;]+);").matcher(p[i]);
                    out.add(m.replaceAll(r -> Matcher.quoteReplacement("L" + classes.getOrDefault(r.group(1), r.group(1)) + ";")));
                }
            }
            rules.append(String.join(" ", out)).append('\n');
        }
        Files.writeString(Path.of(a[4]), rules);
        if (a.length > 6 && !a[6].isEmpty()) targets.addAll(List.of(a[6].split(",")));
        if (a.length > 7) direct(Path.of(a[3]), new HashSet<>(List.of(a[6].split(","))), a[7]);
        List<String> list = new ArrayList<>();
        try (ZipFile z = new ZipFile(a[2])) {
            int i = 0;
            for (String t : targets) {
                var entry = z.getEntry(t + ".class");
                if (entry == null) throw new IllegalStateException("No Minecraft class " + t);
                boolean face = (new ClassReader(z.getInputStream(entry)).getAccess() & Opcodes.ACC_INTERFACE) != 0;
                String n = "rip/antimatter/mixin/rules/R" + i++;
                ClassWriter w = new ClassWriter(0);
                w.visit(Opcodes.V17, face ? Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT : Opcodes.ACC_ABSTRACT | Opcodes.ACC_SUPER, n, null, "java/lang/Object", null);
                AnnotationVisitor m = w.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false), v = m.visitArray("targets");
                v.visit(null, t.replace('/', '.'));
                v.visitEnd();
                m.visit("priority", 1);
                m.visitEnd();
                if (!face) { MethodVisitor c = w.visitMethod(0, "<init>", "()V", null, null); c.visitCode(); c.visitVarInsn(Opcodes.ALOAD, 0); c.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false); c.visitInsn(Opcodes.RETURN); c.visitMaxs(1, 1); c.visitEnd(); }
                w.visitEnd();
                Path o = Path.of(a[3]).resolve(n + ".class");
                Files.createDirectories(o.getParent());
                Files.write(o, w.toByteArray());
                list.add(n.substring(n.lastIndexOf('/') + 1));
            }
        }
        Files.write(Path.of(a[5]), list);
        System.out.println(targets.size() + " classes opened by " + rules.toString().lines().count() + " rules");
    }

    /**
     * A field our patch shares with one of these classes and the original lacks: Mixin would look for it before the plugin has changed the class.
     * The patch reads it from the class itself instead (it is open there). Shared methods the original lacks are an error.
     */
    static void direct(Path ours, Set<String> classes, String original) throws Exception {
        List<String> bad = new ArrayList<>();
        List<Path> all;
        try (var s = Files.walk(ours.resolve("rip/antimatter"))) { all = s.filter(p -> p.toString().endsWith(".class")).toList(); }
        try (ZipFile z = new ZipFile(original)) {
            for (Path p : all) {
                ClassNode c = new ClassNode();
                new ClassReader(Files.readAllBytes(p)).accept(c, 0);
                String target = null;
                Set<String> moved = new TreeSet<>();
                for (AnnotationNode m : c.invisibleAnnotations == null ? List.<AnnotationNode>of() : c.invisibleAnnotations) {
                    if (!m.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")) continue;
                    for (Object v : m.values) if (v instanceof List<?> l) for (Object o : l) {
                        String t = o instanceof Type y ? y.getInternalName() : o instanceof String y ? y.replace('.', '/') : "";
                        if (!classes.contains(t)) continue;
                        ClassNode g = new ClassNode();
                        new ClassReader(z.getInputStream(z.getEntry(t + ".class")).readAllBytes()).accept(g, ClassReader.SKIP_CODE);
                        for (FieldNode f : c.fields) if (shadow(f.visibleAnnotations) && g.fields.stream().noneMatch(x -> x.name.equals(f.name) && x.desc.equals(f.desc))) { moved.add(f.name); target = t; }
                        for (MethodNode f : c.methods) if (shadow(f.visibleAnnotations) && g.methods.stream().noneMatch(x -> x.name.equals(f.name) && x.desc.equals(f.desc))) bad.add(c.name + " shares " + t + "." + f.name + f.desc);
                    }
                }
                if (moved.isEmpty()) continue;
                c.fields.removeIf(f -> moved.contains(f.name));
                for (MethodNode m : c.methods) for (AbstractInsnNode n : m.instructions) if (n instanceof FieldInsnNode f && f.owner.equals(c.name) && moved.contains(f.name)) f.owner = target;
                ClassWriter w = new ClassWriter(0);
                c.accept(w);
                Files.write(p, w.toByteArray());
                System.out.println(c.name.substring(c.name.lastIndexOf('/') + 1) + " reads " + moved + " from " + target.substring(target.lastIndexOf('/') + 1) + " itself");
            }
        }
        if (!bad.isEmpty()) throw new IllegalStateException(String.join("\n", bad));
    }

    static boolean shadow(List<AnnotationNode> l) { return l != null && l.stream().anyMatch(n -> n.desc.equals("Lorg/spongepowered/asm/mixin/Shadow;")); }
}
