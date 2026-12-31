package ee.vance.antimatter.install;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.HookAudit;
import ee.vance.antimatter.core.SectionWalkProof;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * What Antimatter's own checks found while the patches were applied, stored in the game jar: a patch that did not fit
 * switches its feature off for good instead of half working. Read back by plain.Baked when the game starts.
 */
final class Verdicts {
    private Verdicts() {
    }

    static void write(Map<String, byte[]> files, Map<String, List<String>> applied, byte[] levelRenderer) {
        HookAudit.drain();
        if (levelRenderer != null) {
            var node = new org.objectweb.asm.tree.ClassNode();
            new org.objectweb.asm.ClassReader(levelRenderer).accept(node, 0);
            SectionWalkProof.observe(node);
        }
        StringBuilder s = new StringBuilder();
        for (Feature f : Feature.values()) {
            if (Guard.blocked(f)) s.append("off ").append(f.name()).append('\n');
            // "free": patched whatever the switch says, so changing it never needs a new game jar
            if (f.mixinGroup == null || ee.vance.antimatter.mixin.AntimatterMixinPlugin.playerSwitch(f)) s.append("free ").append(f.name()).append('\n');
            else if (f.onAtStart()) s.append("start ").append(f.name()).append('\n');
        }
        s.append("audit ").append(HookAudit.summary().replace('\n', ' ')).append('\n');
        s.append("walk ").append(String.valueOf(SectionWalkProof.reason())).append('\n');
        for (var e : applied.entrySet()) s.append("patched ").append(e.getKey()).append(' ').append(String.join(" ", e.getValue())).append('\n');
        files.put("antimatter-patched.txt", s.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println(HookAudit.summary());
        System.out.println("Section walk: " + (SectionWalkProof.reason() == null ? "short" : SectionWalkProof.reason()));
        System.out.println("Replay: " + ee.vance.antimatter.replay.HookCheck.summary());
    }
}
