package ee.vance.antimatter.core;

import ee.vance.antimatter.platform.Names;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ASTORE;
import static org.objectweb.asm.Opcodes.CHECKCAST;
import static org.objectweb.asm.Opcodes.GETFIELD;
import static org.objectweb.asm.Opcodes.GOTO;
import static org.objectweb.asm.Opcodes.IFEQ;
import static org.objectweb.asm.Opcodes.IFNE;
import static org.objectweb.asm.Opcodes.INVOKEINTERFACE;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.SWAP;

/**
 * Which instructions would shortening LevelRenderer's block entity walk actually skip? Require the exact empty
 * path in Minecraft's final method, including the loop backedge. All code before and after the loop still runs,
 * as does the entire nonempty body. Reject even a single extra instruction on that path or a captured iterator.
 * No class node is kept after the late hook audit.
 */
public final class SectionWalkProof {
    static final String HANDLER = "antimatter$beWalk";
    private static final String RENDERER = "net/minecraft/client/renderer/LevelRenderer";
    private static final String SECTION = "net/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection";
    private static final String MESH = "net/minecraft/client/renderer/chunk/SectionRenderDispatcher$CompiledSection";
    private static final String LIST = "it/unimi/dsi/fastutil/objects/ObjectArrayList";
    private static final String RESULT = "Lit/unimi/dsi/fastutil/objects/ObjectListIterator;";
    private static volatile String reason = "no final section walk available";

    private SectionWalkProof() {
    }

    public static String reason() {
        return reason;
    }

    /** Editions that apply their patches ahead of time hand over the result found then. */
    public static void restore(String stored) {
        reason = stored;
    }

    public static void observe(ClassNode renderer) {
        try {
            reason = inspect(renderer);
        } catch (Throwable ignored) {
            reason = "unreadable final section walk";
        }
    }

    /** Null is a match. Walk Minecraft's method only, without following any calls. */
    static String inspect(ClassNode renderer) {
        if (!RENDERER.equals(renderer.name)) {
            return "wrong section walk target";
        }
        MethodNode render = null;
        for (MethodNode m : renderer.methods) {
            if (Names.is(RENDERER, m.name, "renderLevel")) {
                if (render != null) {
                    return "ambiguous renderLevel";
                }
                render = m;
            }
        }
        if (render == null) {
            return "missing renderLevel";
        }
        MethodInsnNode hook = null;
        for (AbstractInsnNode i : render.instructions) {
            if (i instanceof MethodInsnNode call && call.owner.equals(RENDERER) && call.name.endsWith("$" + HANDLER)) {
                if (hook != null || !call.desc.equals("(" + RESULT + ")" + RESULT)
                        || (call.getOpcode() != INVOKEVIRTUAL && call.getOpcode() != INVOKESPECIAL)) {
                    return "ambiguous section iterator hook";
                }
                hook = call;
            }
        }
        if (hook == null) {
            return "missing direct section iterator hook";
        }
        // MixinExtras pushes the handler receiver either before evaluating the expression or with ALOAD 0, SWAP.
        AbstractInsnNode iterator = previous(hook);
        boolean swap = op(iterator, SWAP);
        if (swap) {
            if (!load(previous(iterator), 0)) {
                return "changed section hook receiver";
            }
            iterator = previous(previous(iterator));
        }
        if (!call(iterator, INVOKEVIRTUAL, LIST, "iterator", "()" + RESULT)
                || !(previous(iterator) instanceof FieldInsnNode field) || !op(field, GETFIELD)
                || !field.owner.equals(RENDERER) || !Names.is(RENDERER, field.name, "visibleSections") || !field.desc.equals("L" + LIST + ";")
                || !load(previous(field), 0) || !swap && !load(previous(previous(field)), 0)) {
            return "changed visible sections iterator";
        }
        AbstractInsnNode store = next(hook);
        AbstractInsnNode head = next(store);
        AbstractInsnNode more = next(head);
        AbstractInsnNode exit = next(more);
        AbstractInsnNode receiver = next(exit);
        AbstractInsnNode take = next(receiver);
        AbstractInsnNode cast = next(take);
        if (!(store instanceof VarInsnNode it) || !op(it, ASTORE) || it.var == 0 || !load(head, it.var)
                || !call(more, INVOKEINTERFACE, "java/util/Iterator", "hasNext", "()Z")
                || !(exit instanceof JumpInsnNode end) || !op(end, IFEQ)
                || !load(receiver, it.var) || !call(take, INVOKEINTERFACE, "java/util/Iterator", "next", "()Ljava/lang/Object;")
                || !(cast instanceof TypeInsnNode type) || !op(type, CHECKCAST) || !type.desc.equals(SECTION)) {
            return "changed section loop header";
        }
        AbstractInsnNode section = next(cast);
        AbstractInsnNode compiled = next(next(section));
        AbstractInsnNode entities = next(compiled);
        AbstractInsnNode list = next(entities);
        AbstractInsnNode empty = next(next(list));
        AbstractInsnNode branch = next(empty);
        // NeoForge's build jumps to the shared backedge when the list is empty. Mojang's own jumps over a backedge of
        // its own ("continue") when it is not.
        boolean ownBackedge = op(branch, IFEQ);
        if (!(section instanceof VarInsnNode s) || !op(s, ASTORE) || s.var == it.var || !load(next(s), s.var)
                || !call(compiled, INVOKEVIRTUAL, SECTION, "getCompiled", "()L" + MESH + ";")
                || !call(entities, INVOKEVIRTUAL, MESH, "getRenderableBlockEntities", "()Ljava/util/List;")
                || !(list instanceof VarInsnNode l) || !op(l, ASTORE) || l.var == it.var || !load(next(l), l.var)
                || !call(empty, INVOKEINTERFACE, "java/util/List", "isEmpty", "()Z")
                || !(branch instanceof JumpInsnNode skip) || !ownBackedge && !op(skip, IFNE)) {
            return "changed empty section test";
        }
        AbstractInsnNode empties = ownBackedge ? next(skip) : next(skip.label);
        AbstractInsnNode last = previous(end.label);
        if (!backTo(empties, head) || !backTo(last, head) || next(last) == null || next(last) != next(end.label)
                || (ownBackedge ? next(skip.label) != next(empties) : empties != last)) {
            return "changed empty section backedge";
        }
        AbstractInsnNode back = last;
        // With a shortened iterator an observer of its position or contents would see different values.
        for (AbstractInsnNode i = ownBackedge ? next(empties) : next(skip); i != back; i = next(i)) {
            if (i == null || i instanceof VarInsnNode v && v.var == it.var) {
                return "section iterator escapes";
            }
        }
        // The compiler reuses this slot for the global block entity monitor. An observer between
        // the loop exit and that next write must get the original iterator too.
        for (AbstractInsnNode i = next(back); i != null; i = next(i)) {
            if (i instanceof VarInsnNode v && v.var == it.var) {
                return op(v, ASTORE) ? null : "section iterator read after the loop";
            }
        }
        return "unknown section iterator lifetime";
    }

    private static boolean backTo(AbstractInsnNode node, AbstractInsnNode head) {
        return node instanceof JumpInsnNode j && op(j, GOTO) && next(j.label) == head;
    }

    private static boolean op(AbstractInsnNode node, int opcode) {
        return node != null && node.getOpcode() == opcode;
    }

    private static boolean load(AbstractInsnNode node, int slot) {
        return node instanceof VarInsnNode v && op(v, ALOAD) && v.var == slot;
    }

    private static boolean call(AbstractInsnNode node, int opcode, String owner, String name, String desc) {
        return node instanceof MethodInsnNode c && op(c, opcode) && c.owner.equals(owner) && Names.is(owner, c.name, name) && c.desc.equals(desc);
    }

    private static AbstractInsnNode next(AbstractInsnNode i) {
        while (i != null && (i = i.getNext()) != null && i.getOpcode() < 0) {
            // Labels, frames and line numbers.
        }
        return i;
    }

    private static AbstractInsnNode previous(AbstractInsnNode i) {
        while (i != null && (i = i.getPrevious()) != null && i.getOpcode() < 0) {
            // Labels, frames and line numbers.
        }
        return i;
    }
}
