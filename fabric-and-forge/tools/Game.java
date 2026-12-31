import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Build tool: Game IN.jar OUT.jar replaced,... moved,... (running names)
 * The game classes this edition brings: all members open and no nests, as the pieces no longer sit in one package. The
 * replaced ones become resources that the plugin puts into the game's class while it loads.
 */
public final class Game {
    public static void main(String[] a) throws Exception {
        Set<String> replaced = new HashSet<>(List.of(a[2].split(","))), all = new HashSet<>(replaced);
        all.addAll(List.of(a[3].split(",")));
        int n = 0;
        try (ZipFile z = new ZipFile(a[0]); ZipOutputStream o = new ZipOutputStream(Files.newOutputStream(Path.of(a[1])))) {
            for (var e : Collections.list(z.entries())) {
                if (e.isDirectory()) continue;
                byte[] b = z.getInputStream(e).readAllBytes();
                String name = e.getName();
                if (name.endsWith(".class") && all.contains(name.substring(0, name.length() - 6))) {
                    ClassNode c = new ClassNode();
                    new ClassReader(b).accept(c, 0);
                    c.nestHostClass = null; c.nestMembers = null; c.outerClass = null;
                    c.access = open(c.access) & ~Opcodes.ACC_FINAL;
                    c.innerClasses.removeIf(i -> all.contains(i.name) && (i.outerName == null || !i.name.startsWith(i.outerName + "$")));
                    for (InnerClassNode i : c.innerClasses) if (all.contains(i.name)) i.access = open(i.access);
                    for (FieldNode f : c.fields) f.access = open(f.access);
                    for (MethodNode m : c.methods) if (!m.name.equals("<clinit>")) m.access = open(m.access);
                    ClassWriter w = new ClassWriter(0);
                    c.accept(w);
                    b = w.toByteArray();
                    n++;
                    if (replaced.contains(c.name)) name = "antimatter-game/" + c.name + ".bin";
                }
                o.putNextEntry(new ZipEntry(name));
                o.write(b);
            }
        }
        System.out.println("game classes brought along: " + replaced.size() + " in place of the game's, " + (n - replaced.size()) + " new");
    }

    static int open(int x) { return x & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED) | Opcodes.ACC_PUBLIC; }
}
