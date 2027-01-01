package ee.vance.antimatter.forge;

import org.objectweb.asm.*;

/** The older font calls GL11 directly. Later releases go through GlStateManager. */
final class FontCalls {
    private FontCalls() { }

    static byte[] separate(byte[] bytes) {
        ClassReader in = new ClassReader(bytes);
        ClassWriter out = new ClassWriter(in, 0);
        in.accept(new ClassVisitor(Opcodes.ASM5, out) {
            @Override public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM5, super.visitMethod(access, name, desc, sig, exceptions)) {
                    @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                        if (op == Opcodes.INVOKESTATIC && owner.equals("org/lwjgl/opengl/GL11") && glyph(name + desc))
                            owner = "ee/vance/antimatter/forge/FontGL";
                        super.visitMethodInsn(op, owner, name, desc, itf);
                    }
                };
            }
        }, 0);
        return out.toByteArray();
    }

    private static boolean glyph(String call) {
        switch (call) {
            case "glColor4f(FFFF)V":
            case "glEnable(I)V":
            case "glDisable(I)V":
            case "glBegin(I)V":
            case "glTexCoord2f(FF)V":
            case "glVertex3f(FFF)V":
            case "glEnd()V": return true;
            default: return false;
        }
    }
}
