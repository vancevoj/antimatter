package ee.vance.antimatter.platform;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.core.Solo;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Which of our drawing features step back next to other mods, decided once before any game class loads. Two ways: a
 * list for the mods that take over drawing as a whole, and for all others a look at their patches: whoever replaces or
 * may skip a piece of the game that one of ours works in gets it, and says so in the log. Features of the simulation,
 * light and memory look at such things themselves when they start (sim/ForeignMixins).
 */
public final class Beside {
    /** Draw the world themselves. */
    private static final Set<String> RENDERERS = Set.of("sodium", "embeddium", "iris", "oculus", "vulkanmod", "canvas", "nvidium");
    /** What only makes sense while the game draws the world its own way. */
    private static final Set<Feature> WORLD = Set.of(Feature.TERRAIN, Feature.TERRAIN_OCCLUSION, Feature.TERRAIN_FACE_SKIP, Feature.TERRAIN_MESHER, Feature.QUICK_SAMPLING, Feature.SECTION_LISTS,
            Feature.GPU_STOPS, Feature.CROWD);
    /** Built on the lists of sections: nothing to do without them. */
    private static final Set<Feature> ON_LISTS = Set.of(Feature.TERRAIN_OCCLUSION, Feature.TERRAIN_FACE_SKIP, Feature.SECTION_LISTS);
    /** Groups of patches that look at other mods by themselves when they start, or that other mods cannot break. Every other group, new ones too, is compared here. */
    private static final Set<String> APART = Set.of("simbe", "simbrain", "simchunk", "simcollide", "simfluid", "simhopper", "simquery", "simstats", "simticks", "sectionindex", "registrylookups", "clientindex", "ambient",
            "lightclient", "lightcolumn", "lightengine", "lightprobe", "lightremesh", "lightsnap", "memids", "memload", "memshapes", "memtemplates", "gridunion", "shapememo", "packfast", "palettereads",
            "model", "biometree", "rings", "keypair", "joinadv", "joinexit", "templatecache", "crowd", "relay", "snappy", "settings", "capes", "instantkeys", "shaderoptions", "bootprobe", "frame", "instant");
    private static final Pattern ENTRY = Pattern.compile("\"([a-z]\\w*)\\.([\\w.$]+)\"");
    private static final String VULKAN = "com/mojang/renderpearl/backend/vulkan/VulkanCommandEncoder";

    /** We take these over at their first line, but let them come to their end when somebody works there (modern/ListsEnd). */
    private static final Set<String> ENDS = Set.of("net/minecraft/client/renderer/LevelRenderer.prepareChunkRenders", "net/minecraft/client/renderer/LevelRenderer.prepareChunkRendersIndirect");
    /** Calls we wrap and always make: only something before or after them is ours. */
    private static final Set<String> ALWAYS = Set.of("net/minecraft/client/renderer/GameRenderer.renderItemInHand");

    /** Patches of ours that replace a method another mod replaces too. Mixin would throw one of the two away, whoever comes second; so ours stays out and the other mod keeps its own. */
    private static final Set<String> LEFT = new HashSet<>();

    /** A patch of another mod. */
    private record Patch(String mod, String name) {
        @Override
        public String toString() {
            return mod + " (" + name.substring(name.lastIndexOf('.') + 1) + ")";
        }
    }

    /**
     * A piece of the game one of our groups works in.
     * whole: we do it in the game's place, so what others hook into its middle or its end would never run.
     * call: only the way there is ours (a call we wrap and may leave out).
     */
    private record Place(String group, boolean whole, boolean call) {
        /** What a patch of another mod that reaches this method means for ours. */
        boolean clash(ForeignPatches.Hit hit, String at) {
            // At the very start: ours are put behind theirs (mixinPriority in our lists), so theirs run, and when they end the method there, neither the game's code nor ours was wanted.
            if (hit.startOnly() && !call) return false;
            if (hit.boundaryOnly() && ENDS.contains(at)) return !(ee.vance.antimatter.modern.ListsEnd.needed = true);
            if (call && ALWAYS.contains(at)) return false;
            return whole || hit.replacesBody();
        }
    }

    private Beside() {
    }

    /** Everything here is decided per feature. */
    public static boolean on() {
        return false;
    }

    public static boolean leavesOut(String patch) {
        return LEFT.contains(patch);
    }

    /** Before the patches are chosen. */
    public static void apply() {
        ForeignPatches.oursLast = true;
        if (Solo.alone()) return;
        Set<String> ids = Mods.ids();
        if (ids != null) for (String r : new java.util.TreeSet<>(RENDERERS)) if (ids.contains(r)) for (Feature f : WORLD) off(f, r + " draws the world");
        try {
            look();
        } catch (Throwable t) {
            Log.warn("The patches of other mods could not be compared with ours: " + t);
        }
    }

    private static void off(Feature f, String why) {
        Guard.disable(f, why);
        if (f == Feature.TERRAIN) for (Feature g : ON_LISTS) Guard.disable(g, why);
    }

    private static void look() throws IOException {
        long t = System.nanoTime();
        Map<String, Map<String, List<Place>>> ours = new HashMap<>(); // class -> method -> what of ours is there
        Map<String, Map<String, String>> replaced = new HashMap<>(); // class -> method our patches replace as a whole -> patch
        String list;
        try (var in = Beside.class.getResourceAsStream("/antimatter.mixins.json")) {
            list = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        for (var m = ENTRY.matcher(list); m.find(); ) {
            String group = m.group(1);
            if (features(group).isEmpty()) continue;
            String name = "ee.vance.antimatter.mixin." + group + "." + m.group(2);
            ClassNode c = read(name, null);
            if (c == null) continue;
            if (!APART.contains(group)) places(group, c, ours);
            else for (MethodNode x : c.methods) for (AnnotationNode a : all(x)) if (a.desc.endsWith("/Overwrite;")) for (String target : targets(c)) replaced.computeIfAbsent(target, k -> new HashMap<>()).put(x.name, name);
        }
        if (ours.isEmpty() && replaced.isEmpty()) return;
        List<Patch> others = others();
        Map<String, String> found = new TreeMap<>(); // group -> who
        List<byte[]> names = new ArrayList<>();
        Set<String> classes = new HashSet<>(ours.keySet());
        classes.addAll(replaced.keySet());
        classes.add(VULKAN);
        for (String c : classes) names.add(c.getBytes(StandardCharsets.UTF_8));
        // One after the other in this thread, never on others: this thread is inside Mixin here and holds the lock every new class needs. Helpers that need a class wait for it, and it would wait for them.
        for (Patch patch : others) {
            String name = patch.name();
            ClassNode c = read(name, names);
            if (c == null) continue;
            for (String target : targets(c)) {
                var here = ours.get(target);
                replaced.getOrDefault(target, Map.of()).forEach((method, own) -> {
                    for (var hit : ForeignPatches.hits(name, c, Set.of(method))) if (!hit.kind().equals("unreadable") && hit.replacesBody() && !hit.at().equals("HEAD")) {
                        if (LEFT.add(own)) Log.info(patch.mod() + " has its own " + target.substring(target.lastIndexOf('/') + 1) + "." + method + ": it stays, ours (" + own.substring("ee.vance.antimatter.mixin.".length()) + ") steps back");
                    }
                });
                // Commands of its own between the game's: ours leaves out waits of the graphics card between commands it knows, and it cannot know these.
                if (target.equals(VULKAN) && Feature.GPU_STOPS.on() && c.methods.stream().anyMatch(m -> all(m).stream().anyMatch(a -> a.desc.contains("/injection/") || a.desc.contains("/injector/") || a.desc.endsWith("/Overwrite;")))) off(Feature.GPU_STOPS, patch + " works on the Vulkan commands");
                if (here == null) continue;
                for (var hit : ForeignPatches.hits(name, c, here.keySet())) {
                    for (var e : here.entrySet()) {
                        if (ForeignPatches.hits(name, c, Set.of(e.getKey())).stream().noneMatch(hit::equals)) continue;
                        for (Place p : e.getValue()) {
                            if (p.clash(hit, target + "." + e.getKey())) say(found, p.group, patch + " changes " + target.substring(target.lastIndexOf('/') + 1) + "." + e.getKey());
                        }
                    }
                }
            }
        }
        found.forEach((group, who) -> features(group).forEach(f -> off(f, who)));
        Log.info("Looked at " + others.size() + " patches of other mods in " + (System.nanoTime() - t) / 1_000_000 + " ms");
    }

    private static void say(Map<String, String> found, String group, String who) {
        found.putIfAbsent(group, who);
    }

    /** Whose patches a group's are. A feature that only needs them as well stays on. */
    private static List<Feature> features(String group) {
        List<Feature> out = new ArrayList<>();
        for (Feature f : Feature.values()) if (f.mainGroup(group) && f.on()) out.add(f);
        if (out.isEmpty()) for (Feature f : Feature.values()) if (f.ownsGroup(group) && !anyMain(group) && f.on()) out.add(f);
        return out;
    }

    private static boolean anyMain(String group) {
        for (Feature f : Feature.values()) if (f.mainGroup(group)) return true;
        return false;
    }

    /** Where a patch of ours works: the methods it names, and the calls it takes over. */
    private static void places(String group, ClassNode c, Map<String, Map<String, List<Place>>> out) {
        for (String target : targets(c)) {
            for (MethodNode m : c.methods) {
                for (AnnotationNode a : all(m)) {
                    String kind = a.desc.substring(a.desc.lastIndexOf('/') + 1, a.desc.length() - 1);
                    if (kind.equals("Overwrite")) add(out, target, m.name, new Place(group, true, false));
                    if (!a.desc.contains("/injection/") && !a.desc.contains("/injector/") || a.values == null) continue;
                    boolean cancels = Boolean.TRUE.equals(value(a, "cancellable"));
                    for (Object o : list(value(a, "method"))) add(out, target, name(String.valueOf(o)), new Place(group, cancels, false));
                    if (!kind.equals("WrapOperation") && !kind.equals("Redirect")) continue;
                    for (Object o : list(value(a, "at"))) {
                        // "Lowner;name(...)...": a call that may not happen any more
                        if (!(o instanceof AnnotationNode at) || !(value(at, "target") instanceof String call)) continue;
                        int s = call.indexOf(';'), p = call.indexOf('(');
                        if (s > 1 && p > s && call.charAt(0) == 'L' && (call.startsWith("Lnet/minecraft/") || call.startsWith("Lcom/mojang/"))) add(out, call.substring(1, s), call.substring(s + 1, p), new Place(group, false, true));
                    }
                }
            }
        }
    }

    private static void add(Map<String, Map<String, List<Place>>> out, String owner, String method, Place p) {
        out.computeIfAbsent(owner, k -> new HashMap<>()).computeIfAbsent(method, k -> new ArrayList<>()).add(p);
    }

    private static String name(String selector) {
        String s = selector.contains("(") ? selector.substring(0, selector.indexOf('(')) : selector;
        return s.substring(s.lastIndexOf(';') + 1);
    }

    private static List<AnnotationNode> all(MethodNode m) {
        List<AnnotationNode> out = new ArrayList<>();
        if (m.visibleAnnotations != null) out.addAll(m.visibleAnnotations);
        if (m.invisibleAnnotations != null) out.addAll(m.invisibleAnnotations);
        return out;
    }

    private static Object value(AnnotationNode a, String key) {
        if (a.values != null) for (int i = 0; i + 1 < a.values.size(); i += 2) if (key.equals(a.values.get(i))) return a.values.get(i + 1);
        return null;
    }

    private static List<?> list(Object v) {
        return v == null ? List.of() : v instanceof List<?> l ? l : List.of(v);
    }

    private static Collection<String> targets(ClassNode c) {
        Set<String> out = new HashSet<>();
        if (c.invisibleAnnotations != null) for (AnnotationNode a : c.invisibleAnnotations) {
            if (!a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")) continue;
            for (Object o : list(value(a, "value"))) if (o instanceof Type y) out.add(y.getInternalName());
            for (Object o : list(value(a, "targets"))) out.add(String.valueOf(o).replace('.', '/'));
        }
        return out;
    }

    /** The outline of a patch. With a list of names: only when one of them stands in it at all, which is quick to see and true for few. */
    private static ClassNode read(String name, List<byte[]> any) {
        try (var in = Beside.class.getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) {
            if (in == null) return null;
            byte[] b = in.readAllBytes();
            if (any != null && !holds(b, any)) return null;
            ClassNode c = new ClassNode();
            new ClassReader(b).accept(c, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            return c;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** One pass over the class: every name begins with the same few letters ("net/minecraft/", "com/mojang/"). */
    private static boolean holds(byte[] b, List<byte[]> any) {
        for (int i = 0; i + 8 < b.length; i++) {
            if (b[i + 3] != '/' || b[i] != 'n' && b[i] != 'c') continue;
            for (byte[] n : any) if (i + n.length <= b.length && java.util.Arrays.equals(b, i, i + n.length, n, 0, n.length)) return true;
        }
        // @Mixin(targets = "net.minecraft...") may write the name with dots
        return new String(b, StandardCharsets.ISO_8859_1).contains("targets");
    }

    /** The patches every other mod lists. */
    private static List<Patch> others() {
        List<Patch> all = new ArrayList<>();
        for (IMixinConfig config : PatchLists.all()) {
            String in = config.getMixinPackage();
            if (in == null || in.startsWith("ee.vance.") || in.startsWith("com.llamalad7.") || Seam.knownPatch(in)) continue;
            String mod = PatchLists.mod(config);
            for (String name : PatchLists.names(config)) all.add(new Patch(mod, name));
        }
        return all;
    }
}
