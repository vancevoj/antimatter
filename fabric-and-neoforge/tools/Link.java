import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.util.*;
import java.util.zip.*;

/**
 * Build tool: Link ours.jar[:more.jar] game.jar[:libraries...] [prefixes] : every reference of our classes to a game class or member that is not there
 * (against a game jar without our own vertex classes: what needs those). One line per class: "class: member, member".
 */
public final class Link {
    static final Map<String, ClassNode> ALL = new HashMap<>();

    static void read(String jars, Set<String> names) throws Exception {
        for (String j : jars.split(java.io.File.pathSeparator)) {
            if (!j.endsWith(".jar")) continue;
            try (ZipFile z = new ZipFile(j)) {
                for (var e : Collections.list(z.entries())) {
                    if (!e.getName().endsWith(".class") || e.getName().startsWith("META-INF/")) continue;
                    ClassNode c = new ClassNode();
                    new ClassReader(z.getInputStream(e).readAllBytes()).accept(c, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    if (names != null && !c.name.startsWith("rip/antimatter/")) continue; // our own versions of game classes are what is asked about
                    ALL.putIfAbsent(c.name, c);
                    if (names != null) names.add(c.name);
                }
            }
        }
    }

    static boolean game(String c) { return c.startsWith("net/minecraft/") || c.startsWith("com/mojang/blaze3d/") || c.startsWith("net/minecraftforge/"); }

    /** Null: a class on the way up is unknown (Java's own, a library). */
    static Boolean has(String owner, String name, String desc, boolean method) {
        if (method && (name.equals("getClass") || name.equals("hashCode") || name.equals("equals") || name.equals("toString"))) return true;
        ClassNode c = ALL.get(owner);
        if (c == null) return null;
        if (method) { for (MethodNode m : c.methods) if (m.name.equals(name) && m.desc.equals(desc)) return true; }
        else for (FieldNode f : c.fields) if (f.name.equals(name) && f.desc.equals(desc)) return true;
        boolean unknown = false;
        List<String> up = new ArrayList<>(c.interfaces);
        if (c.superName != null) up.add(c.superName);
        for (String u : up) {
            Boolean b = has(u, name, desc, method);
            if (b == null) unknown |= !u.equals("java/lang/Object"); else if (b) return true;
        }
        return unknown ? null : false;
    }

    public static void main(String[] a) throws Exception {
        Set<String> ours = new TreeSet<>();
        read(a[0], ours);
        read(a[1], null);
        for (String n : ours) {
            if (n.startsWith("antimatter-game") || !n.startsWith("rip/antimatter/")) continue;
            ClassNode c = ALL.get(n);
            Set<String> bad = new TreeSet<>();
            for (MethodNode m : c.methods) for (AbstractInsnNode i : m.instructions) {
                List<Object[]> refs = new ArrayList<>();
                if (i instanceof MethodInsnNode r) refs.add(new Object[]{r.owner, r.name, r.desc, true});
                if (i instanceof FieldInsnNode r) refs.add(new Object[]{r.owner, r.name, r.desc, false});
                if (i instanceof TypeInsnNode t && !t.desc.startsWith("[")) refs.add(new Object[]{t.desc, null, null, false});
                if (i instanceof InvokeDynamicInsnNode d) for (Object o : d.bsmArgs) if (o instanceof Handle h) refs.add(new Object[]{h.getOwner(), h.getName(), h.getDesc(), h.getTag() > Opcodes.H_PUTSTATIC});
                for (Object[] r : refs) {
                    String o = (String) r[0];
                    if (!game(o)) continue;
                    if (!ALL.containsKey(o)) { bad.add("class " + o.substring(o.lastIndexOf('/') + 1)); continue; }
                    if (r[1] != null && Boolean.FALSE.equals(has(o, (String) r[1], (String) r[2], (boolean) r[3]))) bad.add(o.substring(o.lastIndexOf('/') + 1) + "." + r[1]);
                }
            }
            if (!bad.isEmpty()) System.out.println(n.replace("rip/antimatter/", "") + ": " + String.join(", ", bad));
        }
    }
}
