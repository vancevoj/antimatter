package rip.antimatter.forge;

import rip.antimatter.core.Log;
import org.objectweb.asm.*;

/** Keep Forge in charge of its splash context and synchronization. Draw just before it swaps. */
final class SplashCalls {
    private SplashCalls() {}

    static byte[] overlay(byte[] data) {
        try {
            ClassReader in = new ClassReader(data);
            ClassWriter out = new ClassWriter(in, 0);
            in.accept(new ClassVisitor(Opcodes.ASM5, out) {
                @Override public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] exceptions) {
                    MethodVisitor next = super.visitMethod(access, name, desc, sig, exceptions);
                    if (!("run".equals(name) || "createDisplay".equals(name)) || !"()V".equals(desc)) return next;
                    return new MethodVisitor(Opcodes.ASM5, next) {
                        @Override public void visitMethodInsn(int op, String owner, String name, String type, boolean itf) {
                            if (op == Opcodes.INVOKESTATIC && owner.equals("org/lwjgl/opengl/Display") && name.equals("update"))
                                super.visitMethodInsn(op, "rip/antimatter/early/Instant", "splash", "()V", false);
                            if (op == Opcodes.INVOKESTATIC && owner.equals("org/lwjgl/opengl/Display")
                                    && name.equals("create") && type.equals("(Lorg/lwjgl/opengl/PixelFormat;)V")) {
                                owner = "rip/antimatter/early/GraphicsContext";
                                name = "display";
                            }
                            super.visitMethodInsn(op, owner, name, type, itf);
                        }
                    };
                }
            }, 0);
            return out.toByteArray();
        } catch (RuntimeException mismatch) {
            Log.warn("Keeping the original Forge splash window: " + mismatch);
            return data;
        }
    }
}
