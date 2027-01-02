import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.util.*;
import java.util.zip.*;

/**
 * Check: Reach ours.jar patched-game.jar [libraries...] : everything our classes and our patches inside the game's classes call, read or make has to
 * be there and open to them. What is missing here would end the game with a NoSuchMethodError or IllegalAccessError only when that line runs.
 * References to a class nobody has (another mod's, asked for with care) are listed apart, once per class.
 * --from-patches before the jars: only what can be reached from the patches that are in the game (some of ours is left out beside other mods and never runs).
 */
public final class Reach {
    static final Map<String, ClassNode> ALL = new HashMap<>();

    static List<String> read(String jar, boolean code) throws Exception {
        List<String> names = new ArrayList<>();
        try (ZipFile z = new ZipFile(jar)) {
            for (var e : Collections.list(z.entries())) {
                if (!e.getName().endsWith(".class") || e.getName().startsWith("META-INF/")) continue;
                ClassNode c = new ClassNode();
                new ClassReader(z.getInputStream(e).readAllBytes()).accept(c, (code ? 0 : ClassReader.SKIP_CODE) | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                if (ALL.putIfAbsent(c.name, c) == null) names.add(c.name);
            }
        }
        return names;
    }

    static ClassNode get(String c) {
        ClassNode n = ALL.get(c);
        if (n != null || !c.startsWith("java")) return n;
        try (var in = ClassLoader.getSystemResourceAsStream(c + ".class")) {
            if (in == null) return null;
            n = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(n, ClassReader.SKIP_CODE);
            ALL.put(c, n);
        } catch (java.io.IOException e) { return null; }
        return n;
    }

    static String pack(String c) { return c.substring(0, c.lastIndexOf('/') + 1); }
    static String host(ClassNode n) { return n.nestHostClass != null ? n.nestHostClass : n.name; }
    static boolean below(ClassNode c, String up) { for (; c != null; c = c.superName == null ? null : get(c.superName)) if (c.name.equals(up)) return true; return false; }

    /** {class, access} of the member, null when it is nowhere; a class on the way that nobody has gives an empty answer. */
    static Object[] find(String owner, String name, String desc, boolean method) {
        ClassNode c = get(owner);
        if (c == null) return new Object[0];
        if (method) { for (MethodNode m : c.methods) if (m.name.equals(name) && (m.desc.equals(desc) || (m.access & Opcodes.ACC_VARARGS) != 0 && (m.access & Opcodes.ACC_NATIVE) != 0)) return new Object[]{c, m.access}; }
        else for (FieldNode f : c.fields) if (f.name.equals(name) && f.desc.equals(desc)) return new Object[]{c, f.access};
        List<String> up = new ArrayList<>();
        if (c.superName != null) up.add(c.superName);
        up.addAll(c.interfaces);
        if ((c.access & Opcodes.ACC_INTERFACE) != 0) up.add("java/lang/Object");
        boolean unknown = false;
        for (String u : up) { Object[] r = find(u, name, desc, method); if (r == null) continue; if (r.length > 0) return r; unknown = true; }
        return unknown ? new Object[0] : null;
    }

    static boolean patch(MethodNode m) { return m.name.contains("antimatter$") || m.name.contains("am$"); }
    static String id(String owner, String name, String desc) { return owner + "." + name + desc; }
    private static final Map<String, String> parents = new HashMap<>();

    /** The shortest path from a live patch to an unavailable call. */
    static void path(String id) {
        ArrayDeque<String> calls = new ArrayDeque<>();
        for (String s = id; s != null; s = parents.get(s)) {
            calls.addFirst(s.substring(s.lastIndexOf('/', s.indexOf('(')) + 1, s.indexOf('(')));
        }
        System.out.println("  via " + String.join(" -> ", calls));
    }

    /** The methods of ours that something in the game can lead to; a class that is touched also runs its start block. */
    static Set<String> reached(List<String> game) {
        Set<String> seen = new HashSet<>();
        ArrayDeque<Map.Entry<ClassNode, MethodNode>> next = new ArrayDeque<>();
        for (String g : game) for (MethodNode m : ALL.get(g).methods) if (patch(m) && seen.add(id(g, m.name, m.desc))) next.add(Map.entry(ALL.get(g), m));
        while (!next.isEmpty()) {
            var caller = next.poll();
            for (AbstractInsnNode i : caller.getValue().instructions) {
                List<Handle> to = new ArrayList<>();
                if (i instanceof MethodInsnNode r) to.add(new Handle(Opcodes.H_INVOKEVIRTUAL, r.owner, r.name, r.desc, r.itf));
                if (i instanceof FieldInsnNode r) to.add(new Handle(Opcodes.H_INVOKEVIRTUAL, r.owner, "<clinit>", "()V", false));
                if (i instanceof InvokeDynamicInsnNode d) for (Object o : d.bsmArgs) if (o instanceof Handle h && h.getTag() > Opcodes.H_PUTSTATIC) to.add(h);
                for (Handle h : to) {
                    if (!h.getOwner().startsWith("rip/antimatter/")) continue;
                    Object[] at = find(h.getOwner(), h.getName(), h.getDesc(), true);
                    ClassNode c = at != null && at.length > 0 ? (ClassNode) at[0] : get(h.getOwner());
                    if (c != null) for (MethodNode m : c.methods) {
                        if ((m.name.equals(h.getName()) && m.desc.equals(h.getDesc()) || m.name.equals("<clinit>")) && seen.add(id(c.name, m.name, m.desc))) {
                            parents.put(id(c.name, m.name, m.desc), id(caller.getKey().name, caller.getValue().name, caller.getValue().desc));
                            next.add(Map.entry(c, m));
                        }
                    }
                }
            }
        }
        return seen;
    }

    public static void main(String[] a) throws Exception {
        boolean fromPatches = a[0].equals("--from-patches");
        if (fromPatches) a = Arrays.copyOfRange(a, 1, a.length);
        List<String> ours = read(a[0], true), game = read(a[1], true);
        for (int i = 2; i < a.length; i++) if (a[i].endsWith(".jar") && new java.io.File(a[i]).exists()) read(a[i], false);
        Set<String> run = fromPatches ? reached(game) : null;
        TreeMap<String, TreeSet<String>> bad = new TreeMap<>(), nobody = new TreeMap<>();
        int refs = 0;
        Set<String> look = new LinkedHashSet<>(ours);
        look.addAll(game);
        for (String n : look) {
            ClassNode c = ALL.get(n);
            boolean mine = n.startsWith("rip/antimatter/");
            if (n.contains("/mixin/") && c.invisibleAnnotations != null && c.invisibleAnnotations.stream().anyMatch(x -> x.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;"))) continue; // looked at where it was put in
            for (MethodNode m : c.methods) {
                if (!mine && !patch(m) || run != null && !run.contains(id(n, m.name, m.desc))) continue;
                for (AbstractInsnNode i : m.instructions) {
                    List<Object[]> l = new ArrayList<>();
                    if (i instanceof MethodInsnNode r) l.add(new Object[]{r.owner, r.name, r.desc, true});
                    if (i instanceof FieldInsnNode r) l.add(new Object[]{r.owner, r.name, r.desc, false});
                    if (i instanceof TypeInsnNode t) l.add(new Object[]{t.desc, null, null, false});
                    if (i instanceof InvokeDynamicInsnNode d) for (Object o : d.bsmArgs) if (o instanceof Handle h) l.add(new Object[]{h.getOwner(), h.getName(), h.getDesc(), h.getTag() > Opcodes.H_PUTSTATIC});
                    for (Object[] r : l) {
                        String o = (String) r[0];
                        while (o.startsWith("[")) o = o.length() == 2 ? "java/lang/Object" : o.charAt(1) == 'L' ? o.substring(2, o.length() - 1) : o.substring(1);
                        refs++;
                        ClassNode oc = get(o);
                        String who = n.replace("rip/antimatter/", "") + "." + m.name;
                        if (oc == null) { nobody.computeIfAbsent(o, k -> new TreeSet<>()).add(n.replace("rip/antimatter/", "")); continue; }
                        if ((oc.access & Opcodes.ACC_PUBLIC) == 0 && !pack(o).equals(pack(n)) && (oc.outerClass == null || !host(oc).equals(host(c)))) {
                            // an inner class says in its own entry how open it is
                            boolean open = false;
                            for (InnerClassNode x : oc.innerClasses) if (x.name.equals(o)) open |= (x.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) != 0 && (oc.access & Opcodes.ACC_PUBLIC) != 0;
                            if (!open) bad.computeIfAbsent("closed class " + o, k -> new TreeSet<>()).add(who);
                        }
                        if (r[1] == null || ((String) r[0]).startsWith("[")) continue;
                        Object[] at = find(o, (String) r[1], (String) r[2], (boolean) r[3]);
                        String what = o + "." + r[1] + ((boolean) r[3] ? "" : " ") + r[2];
                        if (at == null) {
                            if (bad.computeIfAbsent("missing " + what, k -> new TreeSet<>()).add(who) && fromPatches) path(id(n, m.name, m.desc));
                            continue;
                        }
                        if (at.length == 0) continue;
                        ClassNode d = (ClassNode) at[0];
                        int x = (int) at[1];
                        boolean ok = (x & Opcodes.ACC_PUBLIC) != 0 || (x & Opcodes.ACC_PRIVATE) != 0 && host(d).equals(host(c)) || (x & Opcodes.ACC_PRIVATE) == 0 && pack(d.name).equals(pack(n))
                                || (x & Opcodes.ACC_PROTECTED) != 0 && below(c, d.name) || d.name.startsWith("java/") && (x & Opcodes.ACC_PROTECTED) != 0 && ((String) r[1]).equals("clone");
                        if (!ok) bad.computeIfAbsent("closed " + what, k -> new TreeSet<>()).add(who);
                    }
                }
            }
        }
        bad.forEach((k, v) -> System.out.println(k + "   " + v.stream().limit(3).toList() + (v.size() > 3 ? " and " + (v.size() - 3) + " more" : "")));
        System.out.println(refs + " references of ours, " + bad.size() + " that would fail; classes nobody has here: " + nobody.size());
        nobody.forEach((k, v) -> System.out.println("   " + k + "   " + v.stream().limit(3).toList()));
    }
}
