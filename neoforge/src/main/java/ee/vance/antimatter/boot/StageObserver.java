package ee.vance.antimatter.boot;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.util.ArrayDeque;
import java.util.HashSet;

/** A stage listener reading a stage or recording counters is harmless. Unknown calls may draw. */
final class StageObserver {
    private static final String STAGE = "net/neoforged/neoforge/client/event/RenderLevelStageEvent";
    private StageObserver() {}

    static boolean check(BusListeners.Target entry) {
        String name = entry.internalName();
        try (var stream = StageObserver.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (stream == null) return false;
            ClassNode owner = new ClassNode();
            new ClassReader(stream).accept(owner, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            var pending = new ArrayDeque<MethodNode>();
            if (entry.method() != null) {
                for (var m : owner.methods) if (m.name.equals(entry.method())) pending.add(m);
            } else {
                // Synthetic lambda names do not identify the particular consumer. Check every candidate.
                for (var m : owner.methods) for (var i : m.instructions) {
                    if (!(i instanceof InvokeDynamicInsnNode d) || !d.desc.endsWith(")Ljava/util/function/Consumer;")) continue;
                    if (!d.bsm.getOwner().equals("java/lang/invoke/LambdaMetafactory")
                            || d.bsmArgs.length < 2 || !(d.bsmArgs[1] instanceof Handle h)
                            || !name.equals(h.getOwner()) || !enqueue(owner, pending, h.getName(), h.getDesc())) return false;
                }
            }
            if (pending.isEmpty()) return false;
            var seen = new HashSet<MethodNode>();
            while (!pending.isEmpty()) {
                var method = pending.remove();
                if (!seen.add(method)) continue;
                if (seen.size() > 64 || (method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) return false;
                for (var i : method.instructions) {
                    if (i instanceof InvokeDynamicInsnNode || i.getOpcode() == Opcodes.NEW) return false;
                    if (i instanceof FieldInsnNode f && !name.equals(f.owner)
                            && !(f.getOpcode() == Opcodes.GETSTATIC && f.owner.equals(STAGE + "$Stage"))) return false;
                    if (!(i instanceof MethodInsnNode call)) continue;
                    if (name.equals(call.owner)) {
                        if (!enqueue(owner, pending, call.name, call.desc)) return false;
                    } else if (!passive(call)) return false;
                }
            }
            return true;
        } catch (Throwable unavailable) {
            return false;
        }
    }

    private static boolean enqueue(ClassNode owner, ArrayDeque<MethodNode> pending, String name, String desc) {
        for (var m : owner.methods) {
            if (m.name.equals(name) && m.desc.equals(desc)) {
                if ((owner.access & Opcodes.ACC_FINAL) == 0
                        && (m.access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL)) == 0) return false;
                pending.add(m);
                return true;
            }
        }
        return false;
    }

    private static boolean passive(MethodInsnNode call) {
        return switch (call.owner) {
            case STAGE -> call.name.equals("getStage");
            case "java/lang/System" -> call.name.equals("nanoTime") || call.name.equals("currentTimeMillis");
            case "java/lang/Thread" -> call.name.equals("currentThread");
            case "java/lang/management/ThreadMXBean" -> call.name.equals("getCurrentThreadCpuTime")
                    || call.name.equals("getCurrentThreadUserTime");
            case "java/lang/Math", "java/lang/StrictMath" -> true;
            default -> false;
        };
    }
}
