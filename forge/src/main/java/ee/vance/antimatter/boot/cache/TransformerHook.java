package ee.vance.antimatter.boot.cache;

import ee.vance.antimatter.core.Log;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.invoke.MethodHandles;
import java.util.function.Function;

/**
 * Puts a caching front in place of ModLauncher's ClassTransformer, in-JVM and without flags.
 *
 * <p>ModLauncher's {@code TransformingClassLoader} calls {@code ClassTransformer.transform(bytes, name, reason)} for
 * every class of the game layer. A subclass with one extra step is generated and defined into ModLauncher's own
 * package (the trusted lookup allows that), an instance is made without a constructor and given the original's
 * fields, and it replaces the loader's transformer. Its {@code transform} asks the hook first; a byte array answer is
 * returned as the class; otherwise the original transform runs and the hook is told the result.
 */
final class TransformerHook {
    static final String SUB = "cpw/mods/modlauncher/AntimatterCachingTransformer";
    private static final String CT = "cpw/mods/modlauncher/ClassTransformer";
    private static final String TDESC = "([BLjava/lang/String;Ljava/lang/String;)[B";

    private TransformerHook() {
    }

    /**
     * Installs the hook into the class loader that loaded Antimatter. Returns the front (a copy of the original
     * transformer with every field, so it also serves to read ModLauncher's parts), or null when that loader is not
     * ModLauncher's or its transformer is not ModLauncher's own.
     */
    static Object install(Function<Object[], Object> hook) throws Exception {
        ClassLoader cl = TransformerHook.class.getClassLoader();
        Class<?> tclClass = Class.forName("cpw.mods.modlauncher.TransformingClassLoader", false, cl);
        if (!tclClass.isInstance(cl)) {
            Log.warn("Transformer front: Antimatter is not loaded by ModLauncher's transforming loader, staying off");
            return null;
        }
        Class<?> ctClass = Class.forName("cpw.mods.modlauncher.ClassTransformer", false, cl);
        Object original = Jvm.get(cl, tclClass, "classTransformer");
        if (original.getClass().getName().equals(SUB.replace('/', '.'))) {
            original.getClass().getField("HOOK").set(null, hook);
            return original;
        }
        if (original.getClass() != ctClass) {
            Log.warn("Transformer front: the loader's transformer is " + original.getClass().getName() + ", not ModLauncher's own; staying off");
            return null;
        }
        MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(ctClass, Jvm.TRUSTED);
        Class<?> sub = lookup.defineClass(subclassBytes());
        Object front = Jvm.U.allocateInstance(sub);
        Jvm.copyFields(ctClass, original, front);
        sub.getField("HOOK").set(null, hook);
        Jvm.put(cl, tclClass, "classTransformer", front);
        return front;
    }

    /** Turns the hook off: the front then only calls the original transform. */
    static void disable(ClassLoader cl) {
        try {
            Class<?> sub = Class.forName(SUB.replace('/', '.'), false, Class.forName("cpw.mods.modlauncher.ClassTransformer", false, cl).getClassLoader());
            sub.getField("HOOK").set(null, null);
        } catch (Throwable ignored) {
        }
    }

    private static byte[] subclassBytes() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String a, String b) {
                return "java/lang/Object";
            }
        };
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, SUB, null, CT, null);
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_VOLATILE, "HOOK", "Ljava/util/function/Function;", null, null).visitEnd();
        MethodVisitor mv = cw.visitMethod(0, "transform", TDESC, null, null);
        mv.visitCode();
        Label withHook = new Label();
        Label miss = new Label();
        mv.visitFieldInsn(Opcodes.GETSTATIC, SUB, "HOOK", "Ljava/util/function/Function;");
        mv.visitVarInsn(Opcodes.ASTORE, 4);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitJumpInsn(Opcodes.IFNONNULL, withHook);
        callSuper(mv);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitLabel(withHook);
        args(mv, false);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/Function", "apply", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
        mv.visitVarInsn(Opcodes.ASTORE, 5);
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, "[B");
        mv.visitJumpInsn(Opcodes.IFEQ, miss);
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "[B");
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitLabel(miss);
        callSuper(mv);
        mv.visitVarInsn(Opcodes.ASTORE, 6);
        args(mv, true);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/Function", "apply", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.ALOAD, 6);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void callSuper(MethodVisitor mv) {
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, CT, "transform", TDESC, false);
    }

    /** Pushes the hook and new Object[]{bytes, name, reason, out-or-null}. */
    private static void args(MethodVisitor mv, boolean withOut) {
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitInsn(Opcodes.ICONST_4);
        mv.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
        for (int i = 0; i < (withOut ? 4 : 3); i++) {
            mv.visitInsn(Opcodes.DUP);
            mv.visitInsn(Opcodes.ICONST_0 + i);
            mv.visitVarInsn(Opcodes.ALOAD, i == 3 ? 6 : i + 1);
            mv.visitInsn(Opcodes.AASTORE);
        }
    }
}
