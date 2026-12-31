package ee.vance.antimatter.animtex;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.spongepowered.asm.mixin.injection.Inject;

import java.util.Arrays;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/** Equal consecutive animation indices perform no upload. Deferral must not replace a real frame in that case. */
class InterpolationHookTest {
    @Test
    void blendHookIsInsideTheFrameChangeGuard() throws Exception {
        var mixin = Class.forName("ee.vance.antimatter.mixin.animtex.InterpolationDataAnimMixin", false, getClass().getClassLoader());
        var hook = Arrays.stream(mixin.getDeclaredMethods()).map(m -> m.getAnnotation(Inject.class))
                .filter(Objects::nonNull).findFirst().orElseThrow();
        var at = hook.at()[0];
        assertEquals("FIELD", at.value());
        assertEquals(0, at.ordinal());

        String target = "net/minecraft/client/renderer/texture/SpriteContents$InterpolationData";
        var sprite = new ClassNode();
        try (var source = getClass().getResourceAsStream("/" + target + ".class")) {
            new ClassReader(Objects.requireNonNull(source)).accept(sprite, ClassReader.SKIP_DEBUG);
        }
        var insns = sprite.methods.stream().filter(m -> m.name.equals(hook.method()[0])).findFirst().orElseThrow().instructions;
        int skipTo = -1;
        int firstRead = -1;
        int upload = -1;
        for (var insn : insns) {
            if (insn instanceof JumpInsnNode j && j.getOpcode() == Opcodes.IF_ICMPEQ && firstRead < 0) {
                skipTo = insns.indexOf(j.label);
            }
            if (insn instanceof FieldInsnNode f && firstRead < 0 && ("L" + f.owner + ";" + f.name + ":" + f.desc).equals(at.target())) {
                firstRead = insns.indexOf(f);
            }
            if (insn instanceof MethodInsnNode call && call.name.equals("upload")) {
                upload = insns.indexOf(call);
            }
        }
        assertTrue(firstRead >= 0 && firstRead < upload && upload < skipTo,
                "The equal-index branch must skip both the blend hook and the sprite upload");
    }
}
