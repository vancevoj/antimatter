package ee.vance.antimatter.core;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Structural self-test for every mixin group (replay and keyframe keep their own, stricter ones).
 *
 * <p>Injections default to {@code require = 0} (antimatter.mixins.json), so a target another mod removed, overwrote or
 * reshaped never stops the game. Instead, after Mixin applied one of our mixins, every injector handler of it must now
 * be called from its target method. One that is not switches the group's feature off for the session with one log
 * line: a feature never runs with part of its hooks (fail closed), the rest of the game is untouched.
 *
 * <p>An injector with an explicit {@code require} in its annotation keeps the author's choice: explicit 0 means the
 * hook is optional by design (the feature copes without it), anything else is checked like the default.
 *
 * <p>Timing: MixinExtras applies some injectors (WrapOperation, ModifyExpressionValue, WrapWithCondition, WrapMethod,
 * and any handler with sugar parameters such as {@code @Local}) after the config plugin's postApply. Those are checked
 * at once when already there, otherwise re-checked on the same class node at the next {@link #drain()} (when the first
 * resource reload decides its split, and at the start of every frame), once that class has finished loading.
 */
public final class HookAudit {
    private static final Set<String> INJECTORS = Set.of(
            "Lorg/spongepowered/asm/mixin/injection/Inject;",
            "Lorg/spongepowered/asm/mixin/injection/Redirect;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyArg;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyArgs;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;",
            "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;",
            "Lcom/llamalad7/mixinextras/injector/ModifyReceiver;",
            "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;",
            "Lcom/llamalad7/mixinextras/injector/WrapWithCondition;",
            "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;",
            "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;",
            "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;");
    /** Applied by MixinExtras after the config plugin's postApply. */
    private static final Set<String> LATE = Set.of(
            "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;",
            "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;",
            "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;",
            "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;");
    private static final String SUGAR = "Lcom/llamalad7/mixinextras/sugar/";

    /** One handler not seen in its target yet, re-checked later on the same (finally transformed) class node. */
    record Pending(String targetClassName, ClassNode target, String mixinName, String handler, List<String> selectors, Feature[] features) {
    }

    private static final List<Pending> PENDING = new ArrayList<>();
    private static volatile boolean hasPending;
    private static int verified;
    private static final List<String> MISSING = new ArrayList<>();

    private HookAudit() {
    }

    /**
     * From the mixin plugin's postApply: checks every required handler of {@code mixin} in {@code target}. A handler
     * that is not there and cannot still arrive switches {@code features} off now.
     */
    public static void check(String targetClassName, ClassNode target, ClassNode mixin, Feature... features) {
        try {
            for (MethodNode handler : mixin.methods) {
                for (AnnotationNode a : annotations(handler)) {
                    if (!INJECTORS.contains(a.desc) || value(a, "require") != null) {
                        continue;
                    }
                    List<String> selectors = selectors(a);
                    // The section iterator needs a proof of its final loop even when already hooked at postApply.
                    if (!handler.name.equals(SectionWalkProof.HANDLER) && landed(target, selectors, handler.name)) {
                        count();
                    } else if (LATE.contains(a.desc) || hasSugar(handler)) {
                        synchronized (PENDING) {
                            PENDING.add(new Pending(targetClassName, target, mixin.name, handler.name, selectors, features));
                            hasPending = true;
                        }
                    } else {
                        missing(targetClassName, mixin.name, handler.name, selectors, features);
                    }
                }
            }
        } catch (Throwable t) {
            for (Feature f : features) {
                Guard.disable(f, "hook audit failed on " + targetClassName + ": " + t);
            }
        }
    }

    /** Re-checks the handlers MixinExtras applies late. Cheap when nothing is pending. */
    public static void drain() {
        if (!hasPending) {
            return;
        }
        List<Pending> now;
        synchronized (PENDING) {
            now = new ArrayList<>(PENDING);
            PENDING.clear();
            hasPending = false;
        }
        for (Pending p : now) {
            if (awaitTransformed(p.targetClassName()) && p.handler().equals(SectionWalkProof.HANDLER)) {
                SectionWalkProof.observe(p.target());
            }
            if (landed(p.target(), p.selectors(), p.handler())) {
                count();
            } else {
                missing(p.targetClassName(), p.mixinName(), p.handler(), p.selectors(), p.features());
            }
        }
        if (!logged && !hasPending) {
            logged = true;
            Log.info("Hook audit: " + summary());
        }
    }

    private static boolean logged;

    /**
     * Another thread may still be transforming that class (mod construction and reload workers load classes too):
     * asking the loader for it waits on its per-class loading lock until the class, late injectors included, is done.
     */
    private static boolean awaitTransformed(String className) {
        try {
            Class.forName(className, false, HookAudit.class.getClassLoader());
            return true;
        } catch (Throwable ignored) {
            // Continue the usual landing check, without granting a section walk proof.
            return false;
        }
    }

    private static synchronized void count() {
        verified++;
    }

    private static void missing(String targetClassName, String mixinName, String handler, List<String> selectors, Feature[] features) {
        String what = targetClassName + "." + String.join("|", selectors) + " (" + mixinName.substring(mixinName.lastIndexOf('/') + 1) + "." + handler + ")";
        synchronized (HookAudit.class) {
            MISSING.add(what);
        }
        for (Feature f : features) {
            Guard.disable(f, "a hook did not apply (another mod changed its target?), so the feature stays off: " + what);
        }
    }

    public static synchronized String summary() {
        return verified + " hooks verified" + (MISSING.isEmpty() ? "" : ", missing: " + String.join(", ", MISSING));
    }

    // ------------------------------------------------------------------ ASM helpers

    private static List<AnnotationNode> annotations(MethodNode m) {
        List<AnnotationNode> out = new ArrayList<>();
        if (m.visibleAnnotations != null) {
            out.addAll(m.visibleAnnotations);
        }
        if (m.invisibleAnnotations != null) {
            out.addAll(m.invisibleAnnotations);
        }
        return out;
    }

    private static boolean hasSugar(MethodNode m) {
        for (List<AnnotationNode>[] params : List.of(nullSafe(m.visibleParameterAnnotations), nullSafe(m.invisibleParameterAnnotations))) {
            for (List<AnnotationNode> list : params) {
                if (list == null) {
                    continue;
                }
                for (AnnotationNode a : list) {
                    if (a.desc.startsWith(SUGAR)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static List<AnnotationNode>[] nullSafe(List<AnnotationNode>[] a) {
        return a == null ? new List[0] : a;
    }

    private static Object value(AnnotationNode a, String key) {
        if (a.values == null) {
            return null;
        }
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            if (key.equals(a.values.get(i))) {
                return a.values.get(i + 1);
            }
        }
        return null;
    }

    private static List<String> selectors(AnnotationNode a) {
        List<String> out = new ArrayList<>();
        Object v = value(a, "method");
        if (v instanceof List<?> l) {
            for (Object o : l) {
                out.add(String.valueOf(o));
            }
        } else if (v != null) {
            out.add(String.valueOf(v));
        }
        return out;
    }

    /**
     * At least one method matching one of the selectors calls the merged handler (Mixin renames it, keeping the end).
     * When another mod wraps the same call (two WrapOperations on one INVOKE), MixinExtras chains them: the target method
     * calls the outer handler and the inner one is called from a method MixinExtras generated in the target class. So a
     * handler called from any method of the target class has landed too (only an injection can put that call there).
     */
    static boolean landed(ClassNode target, List<String> selectors, String handler) {
        if (landedIn(target, selectors, handler)) {
            return true;
        }
        String suffix = "$" + handler;
        for (MethodNode m : target.methods) {
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call && (call.name.equals(handler) || call.name.endsWith(suffix))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean landedIn(ClassNode target, List<String> selectors, String handler) {
        String suffix = "$" + handler;
        for (String selector : selectors) {
            int paren = selector.indexOf('(');
            String name = paren < 0 ? selector : selector.substring(0, paren);
            String desc = paren < 0 ? null : selector.substring(paren);
            for (MethodNode m : target.methods) {
                if (!m.name.equals(name) || (desc != null && !m.desc.equals(desc))) {
                    continue;
                }
                for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn instanceof MethodInsnNode call && (call.name.equals(handler) || call.name.endsWith(suffix))) {
                        return true;
                    }
                }
            }
        }
        // Wrappers of the same call by several mods are chained by MixinExtras: an inner handler is called from the
        // outer one's generated operation (a lambda or bridge in the target class), not from the target method itself.
        // Only applied injector code calls a merged handler, so a call from any synthetic method of the class counts.
        for (MethodNode m : target.methods) {
            if ((m.access & org.objectweb.asm.Opcodes.ACC_SYNTHETIC) == 0 && !m.name.startsWith("mixinextras$") && !m.name.contains("lambda$")) {
                continue;
            }
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(target.name) && (call.name.equals(handler) || call.name.endsWith(suffix))) {
                    return true;
                }
            }
        }
        return false;
    }
}
