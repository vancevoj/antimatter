package ee.vance.antimatter.replay;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Structural self-test for the replay mixins (all injections are {@code require = 0}, so a conflicting mod cannot stop
 * the game). After Mixin applied one of our replay mixins to its target class, every target method named in every
 * injector must now call our handler. Any sentinel, trigger, tap or anchor that did not land turns replay off for the
 * session, because a cache without all its proofs is not exact. Uses only ASM: runs at class transform time.
 */
public final class HookCheck {
    private static final String[] INJECTORS = {
            "Lorg/spongepowered/asm/mixin/injection/Inject;",
            "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;",
            "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;"};

    static int verified;
    static final List<String> MISSING = new ArrayList<>();

    private HookCheck() {
    }

    /**
     * Off when another mod changes LevelRenderer.getLightColor (dynamic light mods add light there every frame without
     * touching the light engine's data layers): Replay then looks the light up every frame. Lives here, not in Replay,
     * because it is set while LevelRenderer is being transformed, where Replay must not be loaded yet.
     */
    static volatile boolean lightShortcut = true;

    private static final String LIGHT_DESC = "(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)I";

    /**
     * The light shortcut (skip the light lookup while a section's light data layers are the same objects) assumes
     * getLightColor reads only those layers. A foreign mixin in it (dynamic light mods add the held torch's light
     * there) breaks that: switch the shortcut off, the light is then looked up every frame.
     */
    private static void checkLight(String targetClassName, ClassNode target) {
        if (!lightShortcut || !"net.minecraft.client.renderer.LevelRenderer".equals(targetClassName)) {
            return;
        }
        for (MethodNode m : target.methods) {
            if (!ee.vance.antimatter.platform.Names.is(target.name, m.name, "getLightColor") || !m.desc.equals(LIGHT_DESC)) {
                continue;
            }
            String foreign = foreignMerge(m);
            for (AbstractInsnNode insn = m.instructions.getFirst(); foreign == null && insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(target.name) && call.name.indexOf('$') > 0
                        && !call.name.startsWith("lambda$") && !call.name.contains("antimatter")) {
                    foreign = call.name;
                }
            }
            if (foreign != null) {
                lightShortcut = false;
                Log.info("Replay: another mod changes LevelRenderer.getLightColor (" + foreign + "), block entity light is looked up every frame");
            }
        }
    }

    /** The mixin that replaced the whole method (an @Overwrite carries @MixinMerged), when it is not ours. */
    private static String foreignMerge(MethodNode m) {
        for (AnnotationNode a : annotations(m)) {
            if (!a.desc.equals("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;") || a.values == null) {
                continue;
            }
            for (int i = 0; i + 1 < a.values.size(); i += 2) {
                if ("mixin".equals(a.values.get(i)) && !String.valueOf(a.values.get(i + 1)).startsWith("ee.vance.antimatter.")) {
                    return String.valueOf(a.values.get(i + 1));
                }
            }
        }
        return null;
    }

    public static void check(String targetClassName, ClassNode target, ClassNode mixin) {
        try {
            checkLight(targetClassName, target);
            for (MethodNode handler : mixin.methods) {
                for (AnnotationNode a : annotations(handler)) {
                    if (!isInjector(a.desc) || handler.name.startsWith("antimatter$opt")) {
                        continue; // optimisations are optional, proofs are not
                    }
                    for (String selector : selectors(a)) {
                        if (landed(target, selector, handler.name)) {
                            verified++;
                        } else {
                            String what = targetClassName + "." + selector + " (" + handler.name + ")";
                            MISSING.add(what);
                            Guard.disable(Feature.REPLAY_BE, "a replay hook did not apply, so the cache cannot be proven exact: " + what);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.warn("Replay hook check failed on " + targetClassName + ": " + t);
            Guard.disable(Feature.REPLAY_BE, "replay hook check failed");
        }
    }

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

    private static boolean isInjector(String desc) {
        for (String s : INJECTORS) {
            if (s.equals(desc)) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static List<String> selectors(AnnotationNode a) {
        List<String> out = new ArrayList<>();
        if (a.values == null) {
            return out;
        }
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            if ("method".equals(a.values.get(i))) {
                Object v = a.values.get(i + 1);
                if (v instanceof List<?> l) {
                    for (Object o : l) {
                        out.add(String.valueOf(o));
                    }
                } else {
                    out.add(String.valueOf(v));
                }
            }
        }
        return out;
    }

    /** At least one target method matching the selector calls the merged handler. */
    private static boolean landed(ClassNode target, String selector, String handler) {
        int paren = selector.indexOf('(');
        String name = paren < 0 ? selector : selector.substring(0, paren);
        String desc = paren < 0 ? null : selector.substring(paren);
        for (MethodNode m : target.methods) {
            if (!m.name.equals(name) || (desc != null && !m.desc.equals(desc))) {
                continue;
            }
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call && (call.name.equals(handler) || call.name.endsWith("$" + handler))) {
                    return true;
                }
            }
        }
        return false;
    }

    public static String summary() {
        return MISSING.isEmpty() ? verified + " hooks verified" : verified + " hooks verified, missing: " + String.join(", ", MISSING);
    }
}
