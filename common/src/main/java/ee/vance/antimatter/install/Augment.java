package ee.vance.antimatter.install;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.*;

/**
 * Prepares Minecraft's own classes for Antimatter, from a short rule file:
 * <pre>
 * open  class             the class, the named members (* = all) and inner class entries become public; final fields stay final (+name: not that one)
 * iface class interface   the class implements an Antimatter interface that only has default methods
 * field class name desc int   a new public field with a starting value (- for none)
 * ctor  class desc old        a new constructor that calls the old one with its first arguments (objects become text where text is wanted)
 * call  class name desc to    a new static method that calls the method of the same name and shape in class "to"
 * after class name desc to method   what a static method returns goes through a method of ours, which gets it first and then the arguments
 * </pre>
 * What the class has already (a loader may add the same) stays as it is.
 * What a version needs beyond that is in {@link Shape}, which runs first.
 * Used by the build (to compile against) and on the player's PC (so no changed Minecraft code is ever shipped).
 */
public final class Augment {
    private final Map<String, Set<String>> open = new HashMap<>();
    private final Map<String, List<String>> ifaces = new HashMap<>();
    private final Map<String, List<String[]>> fields = new HashMap<>();

    private final Map<String, List<String[]>> added = new HashMap<>(), after = new HashMap<>();

    public Augment(List<String> rules) {
        for (String line : rules) {
            String l = line.strip();
            if (l.isEmpty() || l.startsWith("#")) continue;
            String[] p = l.split("\\s+");
            switch (p[0]) {
                case "open" -> open.computeIfAbsent(p[1], k -> new HashSet<>()).addAll(Arrays.asList(p).subList(2, p.length));
                case "iface" -> ifaces.computeIfAbsent(p[1], k -> new ArrayList<>()).add(p[2]);
                case "field" -> fields.computeIfAbsent(p[1], k -> new ArrayList<>()).add(p);
                case "ctor", "call" -> added.computeIfAbsent(p[1], k -> new ArrayList<>()).add(p);
                case "after" -> after.computeIfAbsent(p[1], k -> new ArrayList<>()).add(p);
                default -> throw new IllegalArgumentException("unknown rule: " + l);
            }
        }
    }

    private Set<String> targets;

    public Set<String> targets() {
        if (targets != null) return targets;
        Set<String> s = new TreeSet<>(open.keySet());
        s.addAll(ifaces.keySet());
        s.addAll(fields.keySet());
        s.addAll(added.keySet());
        s.addAll(after.keySet());
        s.addAll(Shape.CLASSES);
        return targets = s;
    }

    /** For loaders, where a class has other names when it is changed. */
    public static boolean shaped(String name) { return Shape.CLASSES.contains(name); }
    public static void shape(ClassNode c) { Shape.change(c); }

    private static int open(int access) { return access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED) | Opcodes.ACC_PUBLIC; }

    /** Whether a class could change at all (it need not be read otherwise). */
    public boolean wants(String name) { return targets().contains(name) || touchesOpened(name); }

    /** The changed class, or null when no rule names it. An inner class that is opened also needs its entry in the outer class. */
    public byte[] apply(String name, byte[] in) {
        if (!wants(name)) return null;
        ClassNode c = new ClassNode();
        new ClassReader(in).accept(c, Shape.CLASSES.contains(name) ? ClassReader.EXPAND_FRAMES : 0);
        if (!change(c)) return null;
        ClassWriter w = new ClassWriter(0);
        c.accept(w);
        return w.toByteArray();
    }

    /** The same on a class that is being loaded (Fabric does this at start). False: nothing to do. */
    public boolean change(ClassNode c) {
        if (Shape.CLASSES.contains(c.name)) Shape.change(c);
        return rules(c);
    }

    /** Only the rules: a loader's game has other names, so there the outline is changed apart (platform/Reshape). */
    public boolean rules(ClassNode c) {
        String name = c.name;
        boolean inner = false;
        for (InnerClassNode i : c.innerClasses) if (open.containsKey(i.name)) { i.access = open(i.access); inner = true; }
        Set<String> names = open.get(name);
        if (names != null) {
            c.access = open(c.access) & ~Opcodes.ACC_FINAL;
            for (FieldNode f : c.fields) {
                if (names.contains(f.name) || names.contains("*")) f.access = open(f.access);
                else if (names.contains("+" + f.name)) f.access = open(f.access) & ~Opcodes.ACC_FINAL;
            }
            for (MethodNode m : c.methods) if (names.contains(m.name) || names.contains("*")) m.access = open(m.access);
        }
        for (String i : ifaces.getOrDefault(name, List.of())) if (!c.interfaces.contains(i)) { c.interfaces.add(i); c.signature = c.signature == null ? null : c.signature + "L" + i + ";"; }
        for (String[] f : fields.getOrDefault(name, List.of())) {
            if (c.fields.stream().anyMatch(x -> x.name.equals(f[2]) && x.desc.equals(f[3]))) continue;
            c.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, f[2], f[3], null, null));
            if (f[4].equals("-")) continue;
            for (MethodNode m : c.methods) {
                if (!m.name.equals("<init>")) continue;
                for (AbstractInsnNode n : m.instructions) if (n instanceof MethodInsnNode s && s.getOpcode() == Opcodes.INVOKESPECIAL && s.name.equals("<init>") && s.owner.equals(c.superName)) {
                    InsnList l = new InsnList();
                    l.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    l.add(new LdcInsnNode(Integer.valueOf(f[4])));
                    l.add(new FieldInsnNode(Opcodes.PUTFIELD, name, f[2], f[3]));
                    m.instructions.insert(n, l);
                    m.maxStack = Math.max(m.maxStack, 2);
                    break;
                }
            }
        }
        for (String[] a : added.getOrDefault(name, List.of())) {
            MethodNode m = a[0].equals("ctor") ? constructor(name, a[2], a[3]) : forward(a[2], a[3], a[4]);
            if (c.methods.stream().noneMatch(x -> x.name.equals(m.name) && x.desc.equals(m.desc))) c.methods.add(m);
        }
        for (String[] a : after.getOrDefault(name, List.of())) {
            MethodNode m = c.methods.stream().filter(x -> x.name.equals(a[2]) && x.desc.equals(a[3])).findFirst().orElseThrow(() -> new IllegalStateException("no method " + String.join(" ", a)));
            String made = Type.getReturnType(m.desc).getDescriptor();
            for (AbstractInsnNode n : m.instructions.toArray()) {
                if (n.getOpcode() != Opcodes.ARETURN) continue;
                int slot = 0;
                for (Type t : Type.getArgumentTypes(m.desc)) { m.instructions.insertBefore(n, new VarInsnNode(t.getOpcode(Opcodes.ILOAD), slot)); slot += t.getSize(); }
                m.instructions.insertBefore(n, new MethodInsnNode(Opcodes.INVOKESTATIC, a[4], a[5], "(" + made + m.desc.substring(1)));
                m.maxStack = Math.max(m.maxStack, 1 + slot);
            }
        }
        return targets().contains(name) || inner;
    }

    private static MethodNode constructor(String owner, String desc, String old) {
        MethodNode m = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", desc, null, null);
        Type[] mine = Type.getArgumentTypes(desc), theirs = Type.getArgumentTypes(old);
        m.visitVarInsn(Opcodes.ALOAD, 0);
        int slot = 1, stack = 1;
        for (int i = 0; i < theirs.length; i++) {
            m.visitVarInsn(mine[i].getOpcode(Opcodes.ILOAD), slot);
            if (!mine[i].equals(theirs[i])) m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/String", "valueOf", "(Ljava/lang/Object;)Ljava/lang/String;", false);
            slot += mine[i].getSize();
            stack += mine[i].getSize();
        }
        for (int i = theirs.length; i < mine.length; i++) slot += mine[i].getSize();
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, owner, "<init>", old, false);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(stack, slot);
        return m;
    }

    private static MethodNode forward(String name, String desc, String to) {
        MethodNode m = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | (desc.contains(";[Ljava/lang/Object;)") ? Opcodes.ACC_VARARGS : 0), name, desc, null, null);
        int slot = 0;
        for (Type t : Type.getArgumentTypes(desc)) { m.visitVarInsn(t.getOpcode(Opcodes.ILOAD), slot); slot += t.getSize(); }
        m.visitMethodInsn(Opcodes.INVOKESTATIC, to, name, desc, false);
        m.visitInsn(Type.getReturnType(desc).getOpcode(Opcodes.IRETURN));
        m.visitMaxs(Math.max(slot, Type.getReturnType(desc).getSize()), slot);
        return m;
    }


    private Set<String> around;

    private boolean touchesOpened(String name) {
        if (around == null) {
            around = new HashSet<>();
            for (String o : open.keySet()) for (int i = o.indexOf('$'); i > 0; i = o.indexOf('$', i + 1)) around.add(o.substring(0, i));
        }
        return around.contains(name);
    }

    /** build use: Augment rules in.jar out.jar */
    public static void main(String[] a) throws IOException {
        Augment g = new Augment(Files.readAllLines(Path.of(a[0]), StandardCharsets.UTF_8));
        Set<String> left = new TreeSet<>(g.targets());
        int n = 0;
        try (ZipFile in = new ZipFile(a[1]); ZipOutputStream out = new ZipOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(Path.of(a[2])), 1 << 20))) {
            out.setLevel(1);
            for (var it = in.entries(); it.hasMoreElements(); ) {
                ZipEntry e = it.nextElement();
                if (!e.getName().endsWith(".class")) continue;
                byte[] b = in.getInputStream(e).readAllBytes();
                String name = e.getName().substring(0, e.getName().length() - 6);
                byte[] r = g.apply(name, b);
                left.remove(name);
                if (r != null) n++;
                ZipEntry to = new ZipEntry(e.getName());
                to.setTimeLocal(java.time.LocalDateTime.of(1980, 1, 1, 0, 0));   // the same bytes every time
                out.putNextEntry(to);
                out.write(r == null ? b : r);
            }
        }
        System.out.println("prepared " + n + " classes" + (left.isEmpty() ? "" : ", NOT FOUND: " + left));
        if (!left.isEmpty()) throw new IllegalStateException("not in this Minecraft: " + left);   // no exit: the build may run this in a process it keeps
    }
}
