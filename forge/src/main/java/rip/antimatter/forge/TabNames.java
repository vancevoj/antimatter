package rip.antimatter.forge;

import org.objectweb.asm.*;

/** Forge draws a separate player list without calling GuiIngame. */
final class TabNames {
    static byte[] patch(byte[] data) {
        ClassReader reader=new ClassReader(data);
        ClassWriter out=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM5,out) {
            @Override public MethodVisitor visitMethod(int access,String method,String descriptor,String signature,String[] exceptions) {
                MethodVisitor to=super.visitMethod(access,method,descriptor,signature,exceptions);
                if (!method.equals("renderPlayerList")) return to;
                return new MethodVisitor(Opcodes.ASM5,to) {
                    @Override public void visitMethodInsn(int op,String owner,String name,String desc,boolean itf) {
                        if (op==Opcodes.INVOKESTATIC && owner.equals("net/minecraft/scoreboard/ScorePlayerTeam")
                                && desc.equals("(Lnet/minecraft/scoreboard/Team;Ljava/lang/String;)Ljava/lang/String;")) {
                            owner="rip/antimatter/capes/TabStars";
                            name="format";
                        }
                        super.visitMethodInsn(op,owner,name,desc,itf);
                    }
                };
            }
        },0);
        return out.toByteArray();
    }
}
