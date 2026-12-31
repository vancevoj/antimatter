package ee.vance.antimatter.worldgen;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Stock Minecraft contracts relied on by the scoped wrapper reuse path, before any mixin transformation. */
class DensityPassContractTest {
    private static final String LEVEL = "net/minecraft/world/level/levelgen/";

    private static ClassNode read(String name) throws IOException {
        ClassNode node = new ClassNode();
        try (var stream = DensityPassContractTest.class.getResourceAsStream("/" + LEVEL + name + ".class")) {
            assertNotNull(stream);
            new ClassReader(stream).accept(node, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        }
        return node;
    }

    @Test
    void stockConstructorBindsWrapDirectlyToTheRouterVisitor() throws IOException {
        int routers = 0;
        for (var method : read("NoiseChunk").methods) {
            if (!method.name.equals("<init>")) continue;
            for (var insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(LEVEL + "NoiseRouter")
                        && call.name.equals("mapAll")) {
                    var bind = assertInstanceOf(InvokeDynamicInsnNode.class, insn.getPrevious());
                    Handle impl = assertInstanceOf(Handle.class, bind.bsmArgs[1]);
                    assertEquals(LEVEL + "NoiseChunk", impl.getOwner());
                    assertEquals("wrap", impl.getName());
                    ++routers;
                }
            }
        }
        assertEquals(1, routers);
    }

    private static List<String> calls(String name) throws IOException {
        var method = read("DensityFunctions$" + name).methods.stream()
                .filter(m -> m.name.equals("mapAll")).findFirst().orElseThrow();
        var out = new ArrayList<String>();
        for (var insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) out.add(call.owner.substring(call.owner.lastIndexOf('/') + 1) + "." + call.name);
        }
        return out;
    }

    @Test
    void wrappersVisitOneChildAndOnlyTheHolderCallsApply() throws IOException {
        assertEquals(List.of("Holder.value", "DensityFunction.mapAll", "Holder$Direct.<init>",
                "DensityFunctions$HolderHolder.<init>", "DensityFunction$Visitor.apply"), calls("HolderHolder"));
        assertEquals(List.of("Holder.value", "DensityFunction.mapAll", "Holder$Direct.<init>",
                "DensityFunctions$Spline$Coordinate.<init>"), calls("Spline$Coordinate"));
    }
}
