package ee.vance.antimatter.events;

import net.minecraftforge.eventbus.api.IEventListener;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.List;

/** One call site per listener. A thrown exception is reported at the original Forge listener index. */
final class Compiler {
    enum Kind {
        /** listener.invoke(e) */
        LISTENER,
        /** consumer.accept(e) */
        CONSUMER,
        /** if (predicate.test(e)) consumer.accept(e) */
        PREDICATE
    }

    /** One call, as the bus would make it. {@code checkCancel}: skipped while the event is cancelled. */
    record Step(Kind kind, Object a, Object b, boolean checkCancel, int index) {
    }

    private static final String LISTENER = "net/minecraftforge/eventbus/api/IEventListener";
    private static final String SUPER = "java/lang/Object";
    private static final String EVENT = "net/minecraftforge/eventbus/api/Event";
    private static final String CANCEL = "net/minecraftforge/eventbus/api/Event";
    private static final Handle CLASS_DATA_AT = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/MethodHandles", "classDataAt",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;I)Ljava/lang/Object;", false);
    /** Calls per generated method (a method over 8000 bytes of bytecode is never JIT compiled). */
    static final int PER_METHOD = 96;
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
    static final IEventListener EMPTY = new IEventListener() {
        @Override
        public void invoke(net.minecraftforge.eventbus.api.Event event) {
        }

        @Override
        public String toString() {
            return "Antimatter dispatch: no listener for this key";
        }
    };

    private Compiler() {
    }

    static IEventListener compile(List<Step> steps, String label, ForgeEvents.Batch batch) throws ReflectiveOperationException {
        if (steps.isEmpty()) {
            return EMPTY;
        }
        List<Object> data = new ArrayList<>();
        data.add(label);
        data.add(batch);
        String name = "ee/vance/antimatter/events/Dispatch";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String a, String b) {
                return "java/lang/Object";
            }
        };
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, name, null, SUPER, new String[]{LISTENER});
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, SUPER, "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor ts = cw.visitMethod(Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null);
        ts.visitCode();
        ts.visitLdcInsn(constant(0, "Ljava/lang/String;"));
        ts.visitInsn(Opcodes.ARETURN);
        ts.visitMaxs(0, 0);
        ts.visitEnd();
        int parts = (steps.size() + PER_METHOD - 1) / PER_METHOD;
        MethodVisitor inv = cw.visitMethod(Opcodes.ACC_PUBLIC, "invoke", "(L" + EVENT + ";)V", null, null);
        inv.visitCode();
        if (parts == 1) {
            body(inv, steps, data);
        } else {
            for (int p = 0; p < parts; p++) {
                inv.visitVarInsn(Opcodes.ALOAD, 0);
                inv.visitVarInsn(Opcodes.ALOAD, 1);
                inv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, name, "part" + p, "(L" + EVENT + ";)V", false);
            }
        }
        inv.visitInsn(Opcodes.RETURN);
        inv.visitMaxs(0, 0);
        inv.visitEnd();
        if (parts > 1) {
            for (int p = 0; p < parts; p++) {
                MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "part" + p, "(L" + EVENT + ";)V", null, null);
                mv.visitCode();
                body(mv, steps.subList(p * PER_METHOD, Math.min(steps.size(), (p + 1) * PER_METHOD)), data);
                mv.visitInsn(Opcodes.RETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
            }
        }
        cw.visitEnd();
        MethodHandles.Lookup l = LOOKUP.defineHiddenClassWithClassData(cw.toByteArray(), List.copyOf(data), true);
        try {
            return (IEventListener) l.findConstructor(l.lookupClass(), java.lang.invoke.MethodType.methodType(void.class)).invoke();
        } catch (ReflectiveOperationException | RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static void body(MethodVisitor mv, List<Step> steps, List<Object> data) {
        for (Step s : steps) {
            Label skip = new Label(), start = new Label(), end = new Label(), failed = new Label();
            mv.visitTryCatchBlock(start, end, failed, "java/lang/Throwable");
            mv.visitLabel(start);
            if (s.checkCancel) {
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitTypeInsn(Opcodes.CHECKCAST, CANCEL);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CANCEL, "isCanceled", "()Z", false);
                mv.visitJumpInsn(Opcodes.IFNE, skip);
            }
            switch (s.kind) {
                case LISTENER -> {
                    mv.visitLdcInsn(constant(add(data, s.a), "L" + LISTENER + ";"));
                    mv.visitVarInsn(Opcodes.ALOAD, 1);
                    mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, LISTENER, "invoke", "(L" + EVENT + ";)V", true);
                }
                case CONSUMER -> {
                    mv.visitLdcInsn(constant(add(data, s.a), "Ljava/util/function/Consumer;"));
                    mv.visitVarInsn(Opcodes.ALOAD, 1);
                    mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/Consumer", "accept", "(Ljava/lang/Object;)V", true);
                }
                case PREDICATE -> {
                    mv.visitLdcInsn(constant(add(data, s.a), "Ljava/util/function/Predicate;"));
                    mv.visitVarInsn(Opcodes.ALOAD, 1);
                    mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/Predicate", "test", "(Ljava/lang/Object;)Z", true);
                    mv.visitJumpInsn(Opcodes.IFEQ, skip);
                    mv.visitLdcInsn(constant(add(data, s.b), "Ljava/util/function/Consumer;"));
                    mv.visitVarInsn(Opcodes.ALOAD, 1);
                    mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/Consumer", "accept", "(Ljava/lang/Object;)V", true);
                }
            }
            mv.visitLabel(end);
            mv.visitJumpInsn(Opcodes.GOTO, skip);
            mv.visitLabel(failed);
            mv.visitVarInsn(Opcodes.ASTORE, 2);
            String batch = "ee/vance/antimatter/events/ForgeEvents$Batch";
            mv.visitLdcInsn(constant(1, "L" + batch + ";"));
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitLdcInsn(s.index());
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, batch, "failure", "(L" + EVENT + ";ILjava/lang/Throwable;)V", false);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitInsn(Opcodes.ATHROW);
            mv.visitLabel(skip);
        }
    }

    private static int add(List<Object> data, Object o) {
        data.add(o);
        return data.size() - 1;
    }

    private static ConstantDynamic constant(int index, String desc) {
        return new ConstantDynamic("_", desc, CLASS_DATA_AT, index);
    }
}
