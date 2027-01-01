package rip.antimatter.boot;

import rip.antimatter.core.Log;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.ClassInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Proof step for the early group: vanilla early listeners are known not to read deferred state, but a mod can
 * mix into them. Every mixin applied to an early listener class is scanned for references to the state that
 * only the late group produces (models, item, block and entity renderers, entity models, particles).
 * One hit and the first load runs in the vanilla order.
 */
public final class MixinScan {
    /** Classes whose state only the late group builds. Calling them or reading their fields counts as a dependency. */
    private static final java.util.Set<String> DEFERRED_TYPES = java.util.Set.of(
            "net/minecraft/client/resources/model/ModelManager",
            "net/minecraft/client/resources/model/BakedModel",
            "net/minecraft/client/renderer/block/BlockModelShaper",
            "net/minecraft/client/renderer/ItemModelShaper",
            "net/minecraft/client/renderer/entity/ItemRenderer",
            "net/minecraft/client/renderer/block/BlockRenderDispatcher",
            "net/minecraft/client/renderer/entity/EntityRenderDispatcher",
            "net/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher",
            "net/minecraft/client/particle/ParticleEngine");
    /** Minecraft getters and fields that hand out deferred state. */
    private static final java.util.Set<String> DEFERRED_MEMBERS = java.util.Set.of(
            "getModelManager", "getItemRenderer", "getBlockRenderer", "getEntityRenderDispatcher",
            "getBlockEntityRenderDispatcher", "particleEngine", "modelManager", "itemRenderer", "blockRenderer",
            "entityRenderDispatcher", "blockEntityRenderDispatcher");

    private MixinScan() {
    }

    /** A call or field access into state that only the background part of the first load builds. */
    static boolean deferred(String owner, String name) {
        return DEFERRED_TYPES.contains(owner) || (owner.equals("net/minecraft/client/Minecraft") && DEFERRED_MEMBERS.contains(name));
    }

    /** Mixins that target a class: the ones Mixin registered for it at startup plus the ones it applied. */
    @SuppressWarnings("unchecked")
    public static Set<IMixinInfo> mixinsOf(String className) {
        Set<IMixinInfo> out = new java.util.HashSet<>();
        try {
            ClassInfo info = ClassInfo.forName(className.replace('.', '/'));
            if (info == null) {
                return out;
            }
            out.addAll(info.getAppliedMixins());
            java.lang.reflect.Field f = ClassInfo.class.getDeclaredField("mixins");
            f.setAccessible(true);
            Object v = f.get(info);
            if (v instanceof Set<?> set) {
                for (Object o : set) {
                    if (o instanceof IMixinInfo mi) {
                        out.add(mi);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /**
     * First call or field read that reaches deferred state, or null. Type checks (instanceof, casts, class
     * constants) do not count: they read no state.
     */
    static String reads(byte[] bytes) {
        org.objectweb.asm.tree.ClassNode cn = new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(cn, org.objectweb.asm.ClassReader.SKIP_DEBUG | org.objectweb.asm.ClassReader.SKIP_FRAMES);
        for (org.objectweb.asm.tree.MethodNode mn : cn.methods) {
            for (org.objectweb.asm.tree.AbstractInsnNode insn : mn.instructions) {
                if (insn instanceof org.objectweb.asm.tree.MethodInsnNode mi) {
                    if (deferred(mi.owner, mi.name)) {
                        return mi.owner + "." + mi.name + " in " + mn.name;
                    }
                } else if (insn instanceof org.objectweb.asm.tree.FieldInsnNode fi) {
                    if (deferred(fi.owner, fi.name)) {
                        return fi.owner + "." + fi.name + " in " + mn.name;
                    }
                }
            }
        }
        return null;
    }

    private static byte[] bytesOf(String className) {
        try (var in = MixinScan.class.getClassLoader().getResourceAsStream(className.replace('.', '/') + ".class")) {
            return in == null ? null : in.readAllBytes();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Returns a reason string when a foreign mixin into one of these classes reads deferred state, else null. */
    public static String check(List<Class<?>> earlyClasses) {
        List<String> seen = new ArrayList<>();
        for (Class<?> c : earlyClasses) {
            if (c.isHidden() || c.getName().contains("$$Lambda")) {
                continue;
            }
            Set<IMixinInfo> mixins = mixinsOf(c.getName());
            for (IMixinInfo m : mixins) {
                String cls = m.getClassName();
                if (cls.matches("rip\\.antimatter\\.(?!shaders\\.).*")) {
                    continue;
                }
                seen.add(c.getSimpleName() + "<-" + cls);
                byte[] bytes = bytesOf(cls);
                if (bytes == null) {
                    // Unknown is not proven safe: the proof step fails closed.
                    return "mixin " + cls + " (" + m.getConfig().getName() + ") on " + c.getSimpleName() + " could not be read to check it";
                }
                String hit = reads(bytes);
                if (hit != null) {
                    return "mixin " + cls + " (" + m.getConfig().getName() + ") on " + c.getSimpleName() + " uses " + hit;
                }
            }
        }
        int probe = mixinsOf("net.minecraft.client.Minecraft").size();
        Log.info("Early listener mixin scan: " + seen.size() + " foreign mixins on " + earlyClasses.size()
                + " classes, none reads deferred state" + (seen.isEmpty() ? "" : ": " + String.join(", ", seen))
                + " (scan check: " + probe + " mixins on Minecraft)");
        return null;
    }
}
