package rip.antimatter.forge;

import rip.antimatter.core.*;
import net.minecraftforge.fml.common.ModContainer;
import net.minecraftforge.fml.common.versioning.ArtifactVersion;
import org.objectweb.asm.*;

import java.util.*;

/** Move our client setup to its earliest legal place after Forge sorts the dependencies. */
public final class Order {
    static byte[] patch(byte[] data) {
        ClassReader reader=new ClassReader(data);
        ClassWriter writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM5,writer) {
            @Override public MethodVisitor visitMethod(int flags,String name,String desc,String signature,String[] ex) {
                MethodVisitor next=super.visitMethod(flags,name,desc,signature,ex);
                if (!name.equals("sort") || !desc.equals("()Ljava/util/List;")) return next;
                return new MethodVisitor(Opcodes.ASM5,next) {
                    @Override public void visitInsn(int op) {
                        if (op==Opcodes.ARETURN)
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"rip/antimatter/forge/Order","first","(Ljava/util/List;)Ljava/util/List;",false);
                        super.visitInsn(op);
                    }
                };
            }
        },0);
        return writer.toByteArray();
    }

    public static List<ModContainer> first(List<ModContainer> order) {
        if (!Feature.BOOT_MOD_ORDER.on() || order==null) return order;
        try {
            int before=0;
            for (int i=0;i<order.size();i++) {
                ModContainer mod=order.get(i);
                if ("antimatter".equals(mod.getModId())) {
                    if (!mod.getDependencies().isEmpty()) return order;
                    if (before==i) return order;
                    List<ModContainer> result=new ArrayList<>(order);
                    result.add(before,result.remove(i));
                    return result;
                }
                if (mod.isImmutable()) before=i+1;
                for (ArtifactVersion later:mod.getDependants()) {
                    if ("*".equals(later.getLabel()) || "antimatter".equals(later.getLabel())) before=i+1;
                }
            }
        } catch (RuntimeException ignored) { /* Keep the loader's own order. */ }
        return order;
    }
}
