package ee.vance.antimatter.worldgen;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** The route is valid only while the entire stock wrap body is the one map lookup and receiver-bound method. */
class NoiseMapperTest {
    @Test
    void mappingCapturesOnlyThisChunk() throws IOException {
        ClassNode chunk = new ClassNode();
        try (var bytes = getClass().getResourceAsStream("/net/minecraft/world/level/levelgen/NoiseChunk.class")) {
            assertNotNull(bytes);
            new ClassReader(bytes).accept(chunk, 0);
        }
        var method = chunk.methods.stream().filter(m -> m.name.equals("wrap")).findFirst().orElseThrow();
        var instructions = new ArrayList<AbstractInsnNode>();
        for (var insn : method.instructions) if (insn.getOpcode() >= 0) instructions.add(insn);
        assertEquals(List.of(ALOAD, GETFIELD, ALOAD, ALOAD, INVOKEDYNAMIC, INVOKEINTERFACE, CHECKCAST, ARETURN),
                instructions.stream().map(AbstractInsnNode::getOpcode).toList());
        assertEquals(0, ((VarInsnNode) instructions.get(0)).var);
        assertEquals("wrapped", ((FieldInsnNode) instructions.get(1)).name);
        assertEquals(1, ((VarInsnNode) instructions.get(2)).var);
        assertEquals(0, ((VarInsnNode) instructions.get(3)).var);
        var bind = (InvokeDynamicInsnNode) instructions.get(4);
        assertEquals("(L" + chunk.name + ";)Ljava/util/function/Function;", bind.desc);
        var target = (Handle) bind.bsmArgs[1];
        assertEquals(chunk.name, target.getOwner());
        assertEquals("wrapNew", target.getName());
        var lookup = (MethodInsnNode) instructions.get(5);
        assertEquals("java/util/Map", lookup.owner);
        assertEquals("computeIfAbsent", lookup.name);
    }
}
