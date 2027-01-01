import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Build tool: Relocate IN.jar OUT.jar from=to... : moves packages (names with slashes), in code, in texts with dots or slashes and in service files.
 * On Forge other mods bring Mixin and ASM too, in other versions: ours get names of their own, so nobody meets.
 */
public final class Relocate {
    private static final List<String[]> MOVES = new ArrayList<>();

    private static String slashes(String s) {
        for (String[] m : MOVES) if (s.startsWith(m[0])) return m[1] + s.substring(m[0].length());
        return s;
    }

    /** Texts: a class name, a descriptor or a path that begins with one of the packages, or contains it after L, /, ; or (. */
    static String text(String s) {
        for (String[] m : MOVES) {
            String fd = m[0].replace('/', '.'), td = m[1].replace('/', '.');
            if (s.contains(m[0])) s = s.replace(m[0], m[1]);
            if (s.contains(fd)) s = s.replace(fd, td);
        }
        return s;
    }

    public static void main(String[] a) throws Exception {
        for (int i = 2; i < a.length; i++) MOVES.add(a[i].split("="));
        Remapper r = new Remapper() {
            @Override public String map(String n) { return slashes(n); }
            @Override public Object mapValue(Object v) { return v instanceof String ? text((String) v) : super.mapValue(v); }
        };
        Set<String> seen = new HashSet<>();
        try (ZipFile z = new ZipFile(a[0]); ZipOutputStream o = new ZipOutputStream(Files.newOutputStream(Paths.get(a[1])))) {
            for (ZipEntry e : Collections.list(z.entries())) {
                if (e.isDirectory()) continue;
                byte[] b = z.getInputStream(e).readAllBytes();
                String n = e.getName();
                if (n.endsWith(".class")) {
                    ClassWriter w = new ClassWriter(0);
                    new ClassReader(b).accept(new ClassRemapper(w, r) {
                        @Override protected MethodVisitor createMethodRemapper(MethodVisitor v) {
                            return new MethodRemapper(v, remapper) {
                                @Override public void visitLdcInsn(Object c) { if (c instanceof String) mv.visitLdcInsn(text((String) c)); else super.visitLdcInsn(c); }
                            };
                        }
                    }, 0);
                    b = w.toByteArray();
                    n = slashes(n);
                } else if (n.startsWith("META-INF/services/") || n.endsWith(".json")) {
                    b = text(new String(b, "UTF-8")).getBytes("UTF-8");
                    n = text(n);
                }
                if (!seen.add(n)) continue;
                o.putNextEntry(new ZipEntry(n));
                o.write(b);
                o.closeEntry();
            }
        }
    }
}
