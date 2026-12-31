package ee.vance.antimatter.worldgen;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/** Access transformers can make the target public before Mixin merges the replacement. */
class SurfaceContextAccessTest {
    private static MethodNode updateY(String name) throws IOException {
        var node = new ClassNode();
        try (var file = SurfaceContextAccessTest.class.getResourceAsStream("/" + name + ".class")) {
            assertNotNull(file, name);
            new ClassReader(file).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return node.methods.stream().filter(m -> m.name.equals("updateY") && m.desc.equals("(IIIIII)V"))
                .findFirst().orElseThrow();
    }

    @Test
    void surfaceOverwriteAcceptsPublicAndStockTargets() throws IOException {
        var target = updateY("net/minecraft/world/level/levelgen/SurfaceRules$Context");
        var mixin = updateY("ee/vance/antimatter/mixin/wglean/SurfaceContextLeanMixin");
        assertEquals(0, target.access & Opcodes.ACC_STATIC);
        int flags = Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC;
        assertEquals(Opcodes.ACC_PUBLIC, mixin.access & flags,
                "A modpack can expose updateY as public before Antimatter runs");
    }
}
