import org.objectweb.asm.*;

import java.util.*;
import java.util.zip.*;

/** Build tool: Fields GAME.jar : "class field descriptor" for every field. */
public final class Fields {
    public static void main(String[] a) throws Exception {
        StringBuilder b = new StringBuilder();
        try (ZipFile z = new ZipFile(a[0])) {
            for (var e : Collections.list(z.entries())) {
                if (!e.getName().endsWith(".class")) continue;
                ClassReader r = new ClassReader(z.getInputStream(e).readAllBytes());
                r.accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override public FieldVisitor visitField(int x, String n, String d, String s, Object v) { b.append(r.getClassName()).append(' ').append(n).append(' ').append(d).append('\n'); return null; }
                }, ClassReader.SKIP_CODE);
            }
        }
        System.out.print(b);
    }
}
