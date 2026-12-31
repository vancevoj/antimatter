package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** The early Mixin patch against the Mixin jar on the build path: same opcode names, fixed ids, loadable classes. */
class MixinPatchTest {
    /** Child-first for Mixin's classes, with the patched ones swapped in. */
    static final class Child extends ClassLoader {
        private final java.util.Map<String, byte[]> swap;

        Child(java.util.Map<String, byte[]> swap) {
            super(MixinPatchTest.class.getClassLoader());
            this.swap = swap;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c == null && name.startsWith("org.spongepowered.asm.")) {
                    byte[] b = swap.get(name.replace('.', '/'));
                    if (b == null) {
                        try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                            if (in != null) {
                                b = in.readAllBytes();
                            }
                        } catch (java.io.IOException e) {
                            throw new ClassNotFoundException(name, e);
                        }
                    }
                    if (b != null) {
                        c = defineClass(name, b, 0, b.length);
                    }
                }
                return c != null ? c : super.loadClass(name, resolve);
            }
        }
    }

    private static byte[] bytes(String internal) throws Exception {
        try (InputStream in = MixinPatchTest.class.getClassLoader().getResourceAsStream(internal + ".class")) {
            assertNotNull(in, internal);
            return in.readAllBytes();
        }
    }

    @Test
    void opcodeNamesEqualOriginal() throws Exception {
        String bc = MixinPatch.UTIL + "Bytecode";
        byte[] patched = MixinPatch.patchBytecode(bytes(bc));
        assertNotNull(patched);
        Child child = new Child(java.util.Map.of(bc, patched, MixinPatch.NAMES, MixinPatch.opcodeNamesHelper()));
        Class<?> c = child.loadClass(bc.replace('/', '.'));
        Method memo = c.getMethod("getOpcodeName", int.class);
        Method orig = c.getDeclaredMethod("getOpcodeName", int.class, String.class, int.class);
        orig.setAccessible(true);
        for (int pass = 0; pass < 3; pass++) {
            for (int op = -5; op < 400; op++) {
                assertEquals(orig.invoke(null, op, "UNINITIALIZED_THIS", 1), memo.invoke(null, op), "opcode " + op);
            }
        }
        assertEquals("INVOKEVIRTUAL", memo.invoke(null, 182));
    }

    @Test
    void idsAreFixedAndClassesLoad() throws Exception {
        String proc = MixinPatch.XFORM + "MixinProcessor";
        String inner = MixinPatch.XFORM + "InnerClassGenerator";
        byte[] p = MixinPatch.patchRandom(bytes(proc), "<init>", null, false);
        byte[] i = MixinPatch.patchRandom(bytes(inner), "getUniqueReference",
                "(Ljava/lang/String;L" + MixinPatch.XFORM + "ClassInfo;)Ljava/lang/String;", true);
        assertNotNull(p);
        assertNotNull(i);
        Child child = new Child(java.util.Map.of(proc, p, inner, i, MixinPatch.IDS, MixinPatch.idsHelper()));
        Class<?> ids = child.loadClass(MixinPatch.IDS.replace('/', '.'));
        UUID s1 = (UUID) ids.getMethod("session").invoke(null);
        assertEquals(s1, ids.getMethod("session").invoke(null));
        Method enter = ids.getMethod("enter", String.class);
        Method inn = ids.getMethod("inner", Object.class);
        enter.invoke(null, "a/b/FooMixin$1");
        Object a = inn.invoke(null, "net.x.Target");
        enter.invoke(null, "a/b/FooMixin$1");
        assertEquals(a, inn.invoke(null, "net.x.Target"));
        enter.invoke(null, "a/b/BarMixin$1");
        assertNotEquals(a, inn.invoke(null, "net.x.Target"));
        // Both patched classes pass ASM's verifier (their static init needs a running Mixin service, so not the JVM's).
        for (byte[] b : new byte[][] {p, i}) {
            java.io.StringWriter w = new java.io.StringWriter();
            org.objectweb.asm.util.CheckClassAdapter.verify(new org.objectweb.asm.ClassReader(b), child, false, new java.io.PrintWriter(w));
            assertEquals("", w.toString());
        }
        Class.forName(proc.replace('/', '.'), false, child).getDeclaredFields();
    }
}
