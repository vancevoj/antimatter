package ee.vance.antimatter.events;

import net.neoforged.bus.api.EventListener;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns a listener list into one class whose {@code invoke} calls every listener in order, each from its own call
 * site with the listener as a constant (class data), so each site is monomorphic and the JIT can inline through it.
 * Per listener it does exactly what the bus's own wrapper would: {@code SubscribeEventListener}'s cancel check with
 * {@code receiveCanceled} read once (NeoForge reads the annotation through a proxy on every call), the predicate of a
 * {@code WithPredicate} consumer, the consumer itself, or the listener's own {@code invoke}.
 */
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
    record Step(Kind kind, Object a, Object b, boolean checkCancel) {
    }

    private static final String LISTENER = "net/neoforged/bus/api/EventListener";
    /** EventListener is sealed; GeneratedEventListener is its open, exported subclass. */
    private static final String SUPER = "net/neoforged/bus/GeneratedEventListener";
    private static final String EVENT = "net/neoforged/bus/api/Event";
    private static final String CANCEL = "net/neoforged/bus/api/ICancellableEvent";
    private static final Handle CLASS_DATA_AT = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/MethodHandles", "classDataAt",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;I)Ljava/lang/Object;", false);
    /** Calls per generated method (a method over 8000 bytes of bytecode is never JIT compiled). */
    static final int PER_METHOD = 96;
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
    static final EventListener EMPTY = new net.neoforged.bus.GeneratedEventListener() {
        @Override
        public void invoke(net.neoforged.bus.api.Event event) {
        }

        @Override
        public String toString() {
            return "Antimatter dispatch: no listener for this key";
        }
    };

    private Compiler() {
    }

    static EventListener compile(List<Step> steps, String label) throws ReflectiveOperationException {
        if (steps.isEmpty()) {
            return EMPTY;
        }
        List<Object> data = new ArrayList<>();
        data.add(label);
        String name = "ee/vance/antimatter/events/Dispatch";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String a, String b) {
                return "java/lang/Object";
            }
        };
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, name, null, SUPER, null);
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
            return (EventListener) l.findConstructor(l.lookupClass(), java.lang.invoke.MethodType.methodType(void.class)).invoke();
        } catch (ReflectiveOperationException | RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static void body(MethodVisitor mv, List<Step> steps, List<Object> data) {
        for (Step s : steps) {
            Label skip = new Label();
            if (s.checkCancel) {
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitTypeInsn(Opcodes.CHECKCAST, CANCEL);
                mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, CANCEL, "isCanceled", "()Z", true);
                mv.visitJumpInsn(Opcodes.IFNE, skip);
            }
            switch (s.kind) {
                case LISTENER -> {
                    mv.visitLdcInsn(constant(add(data, s.a), "L" + LISTENER + ";"));
                    mv.visitVarInsn(Opcodes.ALOAD, 1);
                    mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LISTENER, "invoke", "(L" + EVENT + ";)V", false);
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
