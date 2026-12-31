package ee.vance.antimatter.replay;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A foreign mixin in LevelRenderer.getLightColor (dynamic lights) must switch the light layer shortcut off. */
class HookCheckLightTest {
    private static final String LR = "net/minecraft/client/renderer/LevelRenderer";
    private static final String DESC = "(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)I";

    private static ClassNode levelRendererCalling(String handler) {
        ClassNode cn = new ClassNode();
        cn.name = LR;
        MethodNode m = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "getLightColor", DESC, null, null);
        m.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LR, handler, "(I)I", false));
        m.instructions.add(new InsnNode(Opcodes.IRETURN));
        cn.methods.add(m);
        return cn;
    }

    @Test
    void foreignLightMixinTurnsTheShortcutOff() {
        ClassNode noMixins = new ClassNode();
        HookCheck.check("net.minecraft.client.renderer.LevelRenderer", levelRendererCalling("handler$zza000$antimatter$light"), noMixins);
        HookCheck.check("net.minecraft.client.renderer.LevelRenderer", levelRendererCalling("lambda$getLightColor$0"), noMixins);
        assertTrue(HookCheck.lightShortcut, "our own hook or a lambda is not a foreign change");
        HookCheck.check("net.minecraft.client.renderer.LevelRenderer", levelRendererCalling("handler$zzb000$lambdynlights$onGetLightmapCoordinates"), noMixins);
        assertFalse(HookCheck.lightShortcut);
    }
}
