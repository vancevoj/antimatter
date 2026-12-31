package ee.vance.antimatter.core;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A target another mod removed or overwrote: the handler is not called from it after Mixin applied our mixin. The
 * feature must turn off (one log line), never the game stop, and nothing else may be switched off.
 */
class HookAuditTest {
    private static final String TARGET = "net/minecraft/client/Fake";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String WRAP = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";

    private static ClassNode mixin(String annotation, String handler, Integer require) {
        ClassNode cn = new ClassNode();
        cn.name = "ee/vance/antimatter/mixin/test/FakeMixin";
        MethodNode m = new MethodNode(Opcodes.ACC_PRIVATE, handler, "()V", null, null);
        AnnotationNode a = new AnnotationNode(annotation);
        a.values = new ArrayList<>(List.of("method", List.of("render")));
        if (require != null) {
            a.values.add("require");
            a.values.add(require);
        }
        m.invisibleAnnotations = new ArrayList<>(List.of(a));
        cn.methods.add(m);
        return cn;
    }

    private static ClassNode target(String... calls) {
        ClassNode cn = new ClassNode();
        cn.name = TARGET;
        MethodNode m = new MethodNode(Opcodes.ACC_PUBLIC, "render", "()V", null, null);
        for (String c : calls) {
            m.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, TARGET, c, "()V", false));
        }
        m.instructions.add(new InsnNode(Opcodes.RETURN));
        cn.methods.add(m);
        return cn;
    }

    private static void addCall(ClassNode target, String name) {
        MethodNode m = target.methods.get(0);
        m.instructions.insert(new MethodInsnNode(Opcodes.INVOKESPECIAL, TARGET, name, "()V", false));
    }

    @Test
    void landedHookKeepsTheFeature() {
        Feature f = Feature.LAZY_NAMES;
        assertTrue(f.on());
        HookAudit.check("net.minecraft.client.Fake", target("handler$zza000$antimatter$hook"), mixin(INJECT, "antimatter$hook", null), f);
        assertTrue(f.on());
    }

    @Test
    void wrapChainedBehindAnotherModsWrapHasLanded() {
        // Moonlight and Antimatter both WrapOperation SimpleReloadInstance.create in createReload: MixinExtras calls the
        // outer handler from the target method and ours from a method it generated in the same class.
        Feature f = Feature.BOOT_FADE;
        ClassNode t = target("wrapOperation$zza000$moonlight$early");
        MethodNode bridge = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC, "mixinextras$bridge$create$0", "()V", null, null);
        bridge.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, TARGET, "wrapOperation$zzb000$antimatter$split", "()V", false));
        bridge.instructions.add(new InsnNode(Opcodes.RETURN));
        t.methods.add(bridge);
        assertTrue(HookAudit.landed(t, List.of("render"), "antimatter$split"));
        HookAudit.check("net.minecraft.client.Fake", t, mixin(INJECT, "antimatter$split", null), f);
        assertTrue(f.on());
    }

    @Test
    void missingTargetTurnsOnlyThatFeatureOff() {
        Feature f = Feature.UI_SNAPPY;
        assertTrue(f.on());
        HookAudit.check("net.minecraft.client.Fake", target("someoneElse$overwrite"), mixin(INJECT, "antimatter$gone", null), f);
        assertFalse(f.on(), "a feature must not run with a hook missing");
        assertTrue(Guard.blocked(f));
        assertTrue(Feature.METRONOME.on(), "other features are untouched");
    }

    @Test
    void explicitOptionalHookIsLeftAlone() {
        Feature f = Feature.METRONOME;
        HookAudit.check("net.minecraft.client.Fake", target(), mixin(INJECT, "antimatter$optional", 0), f);
        assertTrue(f.on());
    }

    @Test
    void lateHookIsCheckedAfterMixinExtrasAppliedIt() {
        Feature f = Feature.MOUSE_RESAMPLE;
        ClassNode t = target();
        HookAudit.check("net.minecraft.client.Fake", t, mixin(WRAP, "antimatter$wrap", null), f);
        assertTrue(f.on(), "a WrapOperation may only arrive after postApply");
        addCall(t, "wrapOperation$zzb000$antimatter$wrap"); // MixinExtras' late application on the same class node
        HookAudit.drain();
        assertTrue(f.on());
    }

    @Test
    void wrapperChainedBehindAnotherModsWrapperCounts() {
        // Two mods wrap the same call: MixinExtras calls the inner handler from a generated operation in the target class.
        Feature f = Feature.FORENSICS;
        org.junit.jupiter.api.Assumptions.assumeTrue(f.on(), "another test class switched this feature off");
        ClassNode t = target("wrapOperation$zzc000$othermod$wrap");
        MethodNode bridge = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC, "mixinextras$bridge$render$7", "()V", null, null);
        bridge.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, TARGET, "wrapOperation$zzd000$antimatter$chained", "()V", false));
        bridge.instructions.add(new InsnNode(Opcodes.RETURN));
        t.methods.add(bridge);
        HookAudit.check("net.minecraft.client.Fake", t, mixin(WRAP, "antimatter$chained", null), f);
        HookAudit.drain();
        assertTrue(f.on(), "a wrapper chained behind another mod's wrapper did land");
    }

    @Test
    void lateHookThatNeverArrivesTurnsTheFeatureOff() {
        Feature f = Feature.JOIN_EXIT;
        HookAudit.check("net.minecraft.client.Fake", target(), mixin(WRAP, "antimatter$neverThere", null), f);
        assertTrue(f.on());
        HookAudit.drain();
        assertFalse(f.on());
    }
}
