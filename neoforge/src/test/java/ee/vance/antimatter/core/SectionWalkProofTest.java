package ee.vance.antimatter.core;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.GOTO;
import static org.objectweb.asm.Opcodes.IFEQ;
import static org.objectweb.asm.Opcodes.IFNE;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.SWAP;

class SectionWalkProofTest {
    private static final String LIST = "it/unimi/dsi/fastutil/objects/ObjectArrayList";
    private static final String ITERATOR = "Lit/unimi/dsi/fastutil/objects/ObjectListIterator;";
    private final ClassNode renderer = new ClassNode();
    private final InsnList code;
    private final MethodInsnNode hook;
    private final VarInsnNode store;
    private final JumpInsnNode exit;
    private final JumpInsnNode skip;

    /** Use the project's actual Minecraft + NeoForge class file and model our one expression modifier. */
    SectionWalkProofTest() throws IOException {
        try (var in = getClass().getResourceAsStream("/net/minecraft/client/renderer/LevelRenderer.class")) {
            assertNotNull(in);
            new ClassReader(in).accept(renderer, 0);
        }
        code = renderer.methods.stream().filter(m -> m.name.equals("renderLevel")).findFirst().orElseThrow().instructions;
        AbstractInsnNode get = code.getFirst();
        while (!(get instanceof MethodInsnNode m && m.owner.equals(LIST) && m.name.equals("iterator"))) {
            get = get.getNext();
        }
        hook = new MethodInsnNode(INVOKESPECIAL, renderer.name, "modifyExpressionValue$abc$antimatter$beWalk",
                "(" + ITERATOR + ")" + ITERATOR, false);
        InsnList add = new InsnList();
        add.add(new VarInsnNode(ALOAD, 0));
        add.add(new InsnNode(SWAP));
        add.add(hook);
        code.insert(get, add);
        store = (VarInsnNode) next(hook);
        exit = (JumpInsnNode) next(next(next(store)));
        AbstractInsnNode test = store;
        while (test.getOpcode() != IFNE) {
            test = next(test);
        }
        skip = (JumpInsnNode) test;
    }

    @Test
    void ignoresCallsBeforeAfterAndInTheNonemptyBody() {
        assertNull(SectionWalkProof.inspect(renderer));
        code.insert(probe());
        code.insert(skip, probe());
        code.insert(exit.label, probe());
        assertNull(SectionWalkProof.inspect(renderer));
    }

    /** Mojang's own compiler output: "if (list.isEmpty()) continue;" jumps over a backedge of its own. */
    @Test
    void plainMinecraftsContinueIsTheSameWalk() {
        AbstractInsnNode head = next(store);
        LabelNode top = new LabelNode(), body = new LabelNode();
        code.insertBefore(head, top);
        InsnList own = new InsnList();
        own.add(new JumpInsnNode(GOTO, top));
        own.add(body);
        code.insert(skip, own);
        skip.setOpcode(IFEQ);
        skip.label = body;
        assertNull(SectionWalkProof.inspect(renderer));
        var call = probe();
        code.insert(skip, call);
        assertNotNull(SectionWalkProof.inspect(renderer));
        code.remove(call);
        code.insert(body, new VarInsnNode(ALOAD, store.var));
        assertNotNull(SectionWalkProof.inspect(renderer));
    }

    @Test
    void unaccountedGapBetweenBackedgeAndExitOptsOut() {
        code.insert(next(skip.label), probe());
        assertNotNull(SectionWalkProof.inspect(renderer));
    }

    @Test
    void everyAddedCallOnTheEmptyPathOptsOut() {
        for (AbstractInsnNode i = hook; i != skip; i = next(i)) {
            var call = probe();
            code.insert(i, call);
            assertNotNull(SectionWalkProof.inspect(renderer), "instruction " + i.getOpcode());
            code.remove(call);
        }
        code.insert(skip.label, probe());
        assertNotNull(SectionWalkProof.inspect(renderer));
    }

    @Test
    void bodyMustNotCaptureTheIterator() {
        code.insert(skip, new VarInsnNode(ALOAD, store.var));
        assertNotNull(SectionWalkProof.inspect(renderer));
    }

    @Test
    void iteratorMustNotBeObservedAfterTheLoop() {
        code.insert(exit.label, new VarInsnNode(ALOAD, store.var));
        assertNotNull(SectionWalkProof.inspect(renderer));
    }

    @Test
    void receiverAndIteratorAreExact() {
        for (var i = hook.getPrevious(); i != null; i = i.getPrevious()) {
            if (i instanceof FieldInsnNode f) {
                f.name = "different";
                break;
            }
        }
        assertNotNull(SectionWalkProof.inspect(renderer));
    }

    @Test
    void changedBackedgeOptsOut() {
        ((JumpInsnNode) next(skip.label)).label = skip.label;
        assertNotNull(SectionWalkProof.inspect(renderer));
    }

    @Test
    void predicateMustBeUnchangedEvenWithIdenticalSignature() {
        ((MethodInsnNode) skip.getPrevious()).name = "changed";
        assertNotNull(SectionWalkProof.inspect(renderer));
    }

    @Test
    void missingIndirectOrAmbiguousInjectionOptsOut() {
        code.insert(hook.clone(null));
        assertNotNull(SectionWalkProof.inspect(renderer));
        code.remove(code.getFirst());
        code.remove(hook);
        assertNotNull(SectionWalkProof.inspect(renderer));
    }

    private static AbstractInsnNode next(AbstractInsnNode n) {
        do {
            n = n.getNext();
        } while (n.getOpcode() < 0);
        return n;
    }

    private static MethodInsnNode probe() {
        return new MethodInsnNode(INVOKESTATIC, "test/Hook", "run", "()V", false);
    }
}
