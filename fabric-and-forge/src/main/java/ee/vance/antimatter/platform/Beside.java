package ee.vance.antimatter.platform;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * On older Minecraft Antimatter brings its own vertex classes and gives a few renderer classes their later outline. A
 * mod that patches those same classes expects the game's own. Next to such a mod they all stay as they are, and what
 * needs ours is off. The build writes the list (antimatter-beside.txt): "class name" for the classes we replace,
 * "outline name" for those that only get another outline (a mod may add to them, but not rewrite them), "patch name" for our patches that need the change, "feature id" for the features built on it.
 */
public final class Beside {
    /** Mods that take over drawing: no need to look at their patches one by one. */
    private static final Set<String> RENDERERS = Set.of("sodium", "embeddium", "rubidium", "magnesium", "iris", "oculus", "optifabric", "vulkanmod", "canvas", "immediatelyfast", "flywheel");
    private static final Set<String> CLASSES = new HashSet<>(), OUTLINES = new HashSet<>(), PATCHES = new HashSet<>(), FEATURES = new HashSet<>();
    private static final String REASON;

    static {
        String why = null;
        try (var in = Beside.class.getResourceAsStream("/antimatter-beside.txt")) {
            if (in != null) {
                for (String l : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                    int s = l.indexOf(' ');
                    if (s > 0) (switch (l.substring(0, s)) { case "class" -> CLASSES; case "outline" -> OUTLINES; case "patch" -> PATCHES; default -> FEATURES; }).add(l.substring(s + 1));
                }
                why = find();
            }
        } catch (IOException e) {
            Log.warn("The list of what stands back next to other renderers is unreadable: " + e);
        }
        REASON = why;
        if (why != null) Log.info("Minecraft's own vertex classes stay: " + why);
    }

    private Beside() {
    }

    /** The game's own classes stay. */
    public static boolean on() {
        return REASON != null;
    }

    public static boolean leavesOut(String patch) {
        return on() && PATCHES.contains(patch);
    }

    /** Before the patches are chosen. */
    public static void apply() {
        if (on()) for (Feature f : Feature.values()) if (FEATURES.contains(f.id)) Guard.disable(f, REASON);
        if (!CLASSES.isEmpty() && !ee.vance.antimatter.plain.StillCamera.on()) {
            for (Feature f : new Feature[]{Feature.REPLAY_BE, Feature.TAG_BATCH, Feature.CROWD}) Guard.disable(f, "other mods draw with the camera's rotation in the pose stack on this version");
        }
    }

    private static String find() {
        Set<String> ids = Mods.ids();
        if (ids != null) for (String r : RENDERERS) if (ids.contains(r)) return r + " is installed";
        // Any other mod with a patch on one of the classes.
        List<byte[]> names = new ArrayList<>();
        for (String c : CLASSES) names.add(c.getBytes(StandardCharsets.UTF_8));
        for (String c : OUTLINES) names.add(c.getBytes(StandardCharsets.UTF_8));
        long t = System.nanoTime();
        List<String> all = new ArrayList<>();
        for (var config : PatchLists.all()) {
            String in = config.getMixinPackage();
            if (in == null || in.startsWith("ee.vance.") || in.startsWith("net.fabricmc.fabric.") || in.startsWith("com.llamalad7.")) continue;
            all.addAll(PatchLists.names(config));
        }
        // in this thread only: it holds the lock that helpers would need for a new class
        String hit = null;
        for (String n : all) if (touches(n, names)) { hit = n; break; }
        Log.info("Looked at " + all.size() + " patches of other mods in " + (System.nanoTime() - t) / 1_000_000 + " ms");
        return hit == null ? null : hit + " changes them";
    }

    private static boolean touches(String patch, List<byte[]> names) {
        try (var in = Beside.class.getClassLoader().getResourceAsStream(patch.replace('.', '/') + ".class")) {
            if (in == null) return false;
            byte[] b = in.readAllBytes();
            // The target stands in the Mixin annotation as a type or a text; a mere use of the class has the same words, so look at the annotation only then.
            boolean any = false;
            for (byte[] n : names) any |= contains(b, n);
            return any && targets(b);
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean targets(byte[] b) {
        var c = new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(b).accept(c, org.objectweb.asm.ClassReader.SKIP_CODE | org.objectweb.asm.ClassReader.SKIP_DEBUG);
        if (c.invisibleAnnotations != null) for (var a : c.invisibleAnnotations) {
            if (!a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;") || a.values == null) continue;
            for (Object v : a.values) if (v instanceof List<?> l) for (Object o : l) {
                String t = o instanceof org.objectweb.asm.Type y ? y.getInternalName() : o instanceof String y ? y.replace('.', '/') : "";
                if (CLASSES.contains(t)) return true;
                if (!OUTLINES.contains(t)) continue;
                for (String inner : CLASSES) if (contains(b, inner.getBytes(StandardCharsets.UTF_8))) return true;
                for (var m : c.methods) if (m.visibleAnnotations != null) for (var x : m.visibleAnnotations) if (x.desc.equals("Lorg/spongepowered/asm/mixin/Overwrite;")) return true;
            }
        }
        return false;
    }

    private static boolean contains(byte[] b, byte[] what) {
        outer:
        for (int i = 0, last = b.length - what.length; i <= last; i++) {
            for (int j = 0; j < what.length; j++) if (b[i + j] != what[j]) continue outer;
            return true;
        }
        return false;
    }
}
