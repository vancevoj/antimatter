package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * What QuietChange leaves out: vanilla's blockChanged does nothing but mark the block's neighbourhood
 * (setBlockDirty(pos, flags & 8)), and its other path already skips states of one render group (requiresRender).
 */
class QuietChangeShapeTest {
    private static MethodNode method(String cls, String name, String desc) throws IOException {
        ClassNode node = new ClassNode();
        try (var bytes = QuietChangeShapeTest.class.getResourceAsStream("/" + cls + ".class")) {
            assertNotNull(bytes);
            new ClassReader(bytes).accept(node, 0);
        }
        return node.methods.stream().filter(m -> m.name.equals(name) && (desc == null || m.desc.equals(desc))).findFirst().orElseThrow();
    }

    private static List<String> calls(MethodNode m) {
        List<String> out = new java.util.ArrayList<>();
        for (AbstractInsnNode insn : m.instructions) {
            if (insn instanceof MethodInsnNode mi) {
                out.add(mi.owner + "." + mi.name + mi.desc);
            }
        }
        return out;
    }

    @Test
    void blockChangedOnlyMarksTheNeighbourhood() throws IOException {
        MethodNode m = method("net/minecraft/client/renderer/LevelRenderer", "blockChanged", null);
        assertEquals(List.of("net/minecraft/client/renderer/LevelRenderer.setBlockDirty(Lnet/minecraft/core/BlockPos;Z)V"), calls(m));
    }

    @Test
    void otherPathAlreadyAsksTheRenderGroup() throws IOException {
        MethodNode m = method("net/minecraft/client/renderer/LevelRenderer", "setBlockDirty",
                "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V");
        List<String> c = calls(m);
        assertEquals(true, c.contains("net/minecraft/client/resources/model/ModelManager.requiresRender(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)Z"));
    }
}
