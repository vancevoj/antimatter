package ee.vance.antimatter.core;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.ClassInfo;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Which other mods' mixins change a class, from Mixin's own metadata. Every mixin registered on the class counts, not
 * only Mixin's applied list: in a 174-mod pack that list was empty for every class asked (the render core then cancelled
 * Veil's injections). Accessor and invoker interfaces change no behaviour and never count.
 */
public final class ForeignPatches {
    private static final String OURS = "ee.vance.antimatter.";
    /**
     * The Antimatter Shaders add-on is built against Antimatter's paths: its hooks bind the shader pack's framebuffers,
     * swap the chunk layer shaders and run the pack's passes around vanilla's level render, and never change what is
     * drawn or in what order. Its mixins count as ours, so the fast paths that step aside for unknown hooks stay on.
     */
    private static final String SHADERS = "ee.vance.amshaders.";

    private ForeignPatches() {
    }

    /** One handler of another mod's mixin that reaches a method: its injector kind and injection point. startOnly: a plain injection at the first instruction and nowhere else. */
    public record Hit(String mixin, String handler, String desc, String kind, String at, String target, boolean cancellable, boolean boundaryOnly, boolean startOnly) {
        public Hit(String mixin, String handler, String desc, String kind, String at, String target, boolean cancellable, boolean boundaryOnly) {
            this(mixin, handler, desc, kind, at, target, cancellable, boundaryOnly, false);
        }

        public Hit(String mixin, String handler, String desc, String kind, String at, String target, boolean cancellable) {
            this(mixin, handler, desc, kind, at, target, cancellable, false);
        }

        @Override
        public String toString() {
            return mixin.substring(mixin.lastIndexOf('.') + 1) + "." + handler + " (" + kind + (at.isEmpty() ? "" : " at " + at)
                    + (target.isEmpty() ? "" : " " + target.substring(target.lastIndexOf(';') + 1)) + ")";
        }

        /** It may stop the method before its body (a cancellable head injection) or replaces the body (an overwrite). */
        public boolean replacesBody() {
            return kind.equals("Overwrite") || kind.equals("merged") || kind.equals("unreadable") || cancellable && at.equals("HEAD");
        }
    }

    /** Every mixin Mixin knows for the class (internal or dotted name): applied and registered. */
    public static Set<IMixinInfo> registered(String className) {
        Set<IMixinInfo> out = new LinkedHashSet<>();
        collectRegistered(className, out);
        if (Solo.alone()) out.removeIf(m -> ee.vance.antimatter.platform.Seam.knownPatch(m.getClassName()));
        return out;
    }

    /** Existing callers use all the metadata available. A skipped call needs the complete set. */
    private static boolean collectRegistered(String className, Set<IMixinInfo> out) {
        try {
            ClassInfo info = ClassInfo.forName(className.replace('.', '/'));
            if (info == null) {
                return false;
            }
            out.addAll(info.getAppliedMixins());
            java.lang.reflect.Field f = ClassInfo.class.getDeclaredField("mixins");
            f.setAccessible(true);
            if (f.get(info) instanceof Set<?> set) {
                boolean complete = true;
                for (Object o : set) {
                    if (o instanceof IMixinInfo m) {
                        out.add(m);
                    } else {
                        complete = false;
                    }
                }
                return complete;
            }
        } catch (Throwable ignored) {
            // what was read so far
        }
        return false;
    }

    /** A skipped graphics operation needs complete metadata, including shader integrations. */
    public static boolean unmodifiedByOthers(Class<?> type) {
        Set<IMixinInfo> all = new LinkedHashSet<>();
        if (!collectRegistered(type.getName(), all) || all.isEmpty()) return false;
        for (IMixinInfo mi : all) {
            if (!mi.getClassName().startsWith(OURS) && !hits(mi.getClassName(), node(mi), Set.of()).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** Space-separated other mods' mixins that change any of the classes (accessor interfaces left out), or null if none. */
    public static String on(String... classNames) {
        StringBuilder sb = new StringBuilder();
        for (String name : classNames) {
            for (Hit h : hits(name, Set.of())) {
                if (!sb.isEmpty()) {
                    sb.append(' ');
                }
                sb.append(h.mixin());
            }
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    /** Other mods' handlers that reach the method (see {@link #hits}), as text, or null when there are none. */
    public static String touching(String className, String method) {
        return text(hits(className, Set.of(method)));
    }

    public static String text(List<Hit> hits) {
        if (hits.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (Hit x : hits) {
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append(x.mixin()).append('.').append(x.handler());
        }
        return sb.toString();
    }

    /**
     * Other mods' handlers that reach one of the methods: an injector whose {@code method} selector names it (or is a
     * wildcard or regex), or a method of the mixin with the same name (an overwrite or a merged replacement). An empty
     * set: one hit per behaviour-changing mixin on the class. A mixin whose class node cannot be read is one hit.
     */
    public static List<Hit> hits(String className, Set<String> methods) {
        return hits(className, methods, false);
    }

    /** A call that might disappear entirely needs to account for the shader add-on's callbacks as well. */
    public static List<Hit> hits(String className, Set<String> methods, boolean includeShaders) {
        List<Hit> out = new ArrayList<>();
        for (IMixinInfo mi : registered(className)) {
            if (!mi.getClassName().startsWith(OURS) && (includeShaders || !mi.getClassName().startsWith(SHADERS))) {
                out.addAll(hits(mi.getClassName(), node(mi), methods));
            }
        }
        return out;
    }

    /** Include shader callbacks and reject partial metadata. Only an exact selector can exclude an overload. */
    public static String observerExcept(String className, String method, String unreachableDescriptor, Set<String> unrelated) {
        Set<IMixinInfo> mixins = new LinkedHashSet<>();
        if (!collectRegistered(className, mixins) || mixins.isEmpty()) return "missing mixin information";
        for (IMixinInfo mi : mixins) {
            if (mi.getClassName().startsWith(OURS)) continue;
            String observer = observerExcept(node(mi), className, method, unreachableDescriptor, unrelated);
            if (observer != null) return mi.getClassName() + "." + observer;
        }
        return null;
    }

    static String observerExcept(ClassNode cn, String className, String method, String descriptor, Set<String> unrelated) {
        if (cn == null || cn.methods == null) return "(unreadable)";
        if (accessorsOnly(cn)) return null;
        String owner = "L" + className.replace('.', '/') + ";";
        String exact = method + descriptor;
        for (MethodNode mn : cn.methods) {
            if (mn == null || mn.name == null || mn.name.isBlank()) return "(unreadable)";
            if (has(mn, "Lorg/spongepowered/asm/mixin/Shadow;")) continue;
            if (method.equals(mn.name)) return mn.name; // Direct replacement, even with a matching descriptor.
            for (List<AnnotationNode> list : java.util.Arrays.asList(mn.visibleAnnotations, mn.invisibleAnnotations)) {
                if (list == null) continue;
                for (AnnotationNode a : list) {
                    if (mayObserve(a, owner, method, exact, unrelated)) return mn.name;
                }
            }
        }
        return null;
    }

    private static boolean mayObserve(AnnotationNode a, String owner, String method, String exact, Set<String> unrelated) {
        if (a == null || a.desc == null) return true;
        boolean injector = a.desc.startsWith("Lorg/spongepowered/asm/mixin/injection/")
                || a.desc.startsWith("Lcom/llamalad7/mixinextras/injector/");
        if (a.values == null) return injector;
        if ((a.values.size() & 1) != 0) return true;
        boolean found = false, excluded = false, other = false;
        for (int i = 0; i < a.values.size(); i += 2) {
            Object key = a.values.get(i);
            if ("target".equals(key)) return true; // Alternate selectors such as @Desc.
            if (!"method".equals(key)) continue;
            if (found) return true;
            found = true;
            Object value = a.values.get(i + 1);
            List<?> selectors = value instanceof List<?> l ? l : java.util.Collections.singletonList(value);
            if (selectors.isEmpty()) return true;
            for (Object selector : selectors) {
                if (!(selector instanceof String s)) return true;
                if (s.startsWith(owner)) s = s.substring(owner.length());
                if (s.equals(exact)) {
                    excluded = true;
                } else if (!s.equals(method) && unrelated.contains(s)) {
                    // A separate hook can target an unrelated known method by name alone.
                    // Keep rejecting a selector list that mixes it with the excluded overload.
                    other = true;
                } else {
                    // Leave unrelated full signatures alone. Without a concrete selector, keep the call.
                    int paren = s.indexOf('(');
                    if (paren <= 0 || s.indexOf(')') <= paren || s.endsWith(")") || s.contains("*")) return true;
                    String name = s.substring(0, paren);
                    if (name.equals(method) || !name.matches("[a-zA-Z_$][a-zA-Z0-9_$]*|<init>|<clinit>")) return true;
                    other = true;
                }
            }
        }
        return (injector && !found) || (excluded && (!injector || other));
    }

    /** The hits of one mixin class node (null: unreadable). */
    public static List<Hit> hits(String mixin, ClassNode cn, Set<String> methods) {
        List<Hit> out = new ArrayList<>();
        if (cn == null || cn.methods == null) {
            out.add(new Hit(mixin, "(unreadable)", "", "unreadable", "", "", true));
            return out;
        }
        if (accessorsOnly(cn)) {
            return out;
        }
        if (methods.isEmpty()) {
            out.add(new Hit(mixin, "*", "", "mixin", "", "", true));
            return out;
        }
        for (MethodNode mn : cn.methods) {
            if (has(mn, "Lorg/spongepowered/asm/mixin/Shadow;")) {
                continue;
            }
            Hit h = injector(mixin, mn, methods);
            if (h == null && methods.contains(mn.name) && mn.name.charAt(0) != '<') { // every patch class has a constructor of its own, it replaces nothing
                h = new Hit(mixin, mn.name, mn.desc, has(mn, "Lorg/spongepowered/asm/mixin/Overwrite;") ? "Overwrite" : "merged", "", "", true);
            }
            if (h != null) {
                out.add(h);
            }
        }
        return out;
    }

    /**
     * Other mods' {@code @Mutable} accessors on the class (as "mixin.method"): they may rewrite final fields after
     * construction, so data derived from those fields and kept must be checked before use. Empty when there are none.
     */
    public static List<String> mutators(String className) {
        List<String> out = new ArrayList<>();
        for (IMixinInfo mi : registered(className)) {
            if (mi.getClassName().startsWith(OURS)) {
                continue;
            }
            ClassNode cn = node(mi);
            if (cn == null || cn.methods == null) {
                out.add(mi.getClassName() + " (unreadable)");
                continue;
            }
            for (MethodNode mn : cn.methods) {
                if (has(mn, "Lorg/spongepowered/asm/mixin/Mutable;")) {
                    out.add(mi.getClassName() + "." + mn.name);
                }
            }
        }
        return out;
    }

    private static ClassNode node(IMixinInfo mi) {
        try {
            return ee.vance.antimatter.platform.Names.readable(mi.getClassName(), mi.getClassNode(0));
        } catch (Throwable t) {
            return null;
        }
    }

    /** The handler's injector annotation when its method selector names one of the methods, else null. */
    public static Hit injector(String mixin, MethodNode mn, Set<String> methods) {
        for (List<AnnotationNode> list : java.util.Arrays.asList(mn.visibleAnnotations, mn.invisibleAnnotations)) {
            if (list == null) {
                continue;
            }
            for (AnnotationNode a : list) {
                if (a.values == null || a.desc.equals("Lorg/spongepowered/asm/mixin/Shadow;") || !names(a, methods)) {
                    continue;
                }
                String at = "";
                String target = "";
                boolean cancellable = false;
                for (int i = 0; i + 1 < a.values.size(); i += 2) {
                    Object k = a.values.get(i);
                    Object v = a.values.get(i + 1);
                    if ("cancellable".equals(k)) {
                        cancellable = Boolean.TRUE.equals(v);
                    } else if ("at".equals(k)) {
                        Object first = v instanceof List<?> l && !l.isEmpty() ? l.get(0) : v;
                        if (first instanceof AnnotationNode an && an.values != null) {
                            for (int j = 0; j + 1 < an.values.size(); j += 2) {
                                if ("value".equals(an.values.get(j))) {
                                    at = String.valueOf(an.values.get(j + 1));
                                } else if ("target".equals(an.values.get(j))) {
                                    target = String.valueOf(an.values.get(j + 1));
                                }
                            }
                        }
                    }
                }
                String kind = a.desc.substring(a.desc.lastIndexOf('/') + 1, a.desc.length() - 1);
                return new Hit(mixin, mn.name, mn.desc, kind, at, target, cancellable, boundaryOnly(a), at.equals("HEAD") && boundaryOnly(a) && points(a) == 1);
            }
        }
        return null;
    }

    private static int points(AnnotationNode injection) {
        for (int i = 0; i + 1 < injection.values.size(); i += 2) {
            if ("at".equals(injection.values.get(i))) return injection.values.get(i + 1) instanceof List<?> l ? l.size() : 1;
        }
        return 0;
    }

    /** A plain injection at the start or end cannot observe iterations inside the body. Reject slices and shifts. */
    private static boolean boundaryOnly(AnnotationNode injection) {
        if (!"Lorg/spongepowered/asm/mixin/injection/Inject;".equals(injection.desc)) {
            return false;
        }
        boolean found = false;
        for (int i = 0; i + 1 < injection.values.size(); i += 2) {
            Object key = injection.values.get(i);
            if ("slice".equals(key)) {
                return false;
            }
            if (!"at".equals(key)) {
                continue;
            }
            Object value = injection.values.get(i + 1);
            if (!(value instanceof List<?> points) || points.isEmpty()) {
                return false;
            }
            for (Object o : points) {
                if (!(o instanceof AnnotationNode point) || point.values == null || point.values.size() != 2
                        || !"value".equals(point.values.get(0))
                        || !Set.of("HEAD", "RETURN", "TAIL").contains(point.values.get(1))) {
                    return false;
                }
                found = true;
            }
        }
        return found;
    }

    /** The annotation's {@code method} selector names one of the methods (a wildcard or regex counts as naming all). */
    static boolean names(AnnotationNode a, Set<String> methods) {
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            if (!"method".equals(a.values.get(i))) {
                continue;
            }
            Object v = a.values.get(i + 1);
            for (Object o : v instanceof List<?> l ? l : List.of(v)) {
                String s = String.valueOf(o);
                String ctor = constructorSelector(s);
                if (ctor != null) {
                    // "<init>*" or "<init>(...)V": constructors only (static init for <clinit>), never a named method
                    if (methods.contains(ctor)) {
                        return true;
                    }
                    continue;
                }
                if (s.contains("*") || s.startsWith("/")) {
                    return true;
                }
                String name = s.contains("(") ? s.substring(0, s.indexOf('(')) : s;
                if (name.contains(";")) {
                    name = name.substring(name.lastIndexOf(';') + 1);
                }
                if (methods.contains(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * "&lt;init&gt;" or "&lt;clinit&gt;" when the selector can only select constructors or the static initializer (a bare name,
     * the name with a descriptor, or the name followed by a wildcard, as in Mixin's "&lt;init&gt;*"), else null.
     */
    public static String constructorSelector(Object selector) {
        if (!(selector instanceof String s)) {
            return null;
        }
        for (String n : new String[]{"<init>", "<clinit>"}) {
            if (s.equals(n) || s.equals(n + "*") || s.startsWith(n + "(")) {
                return n;
            }
        }
        return null;
    }

    static boolean accessorsOnly(ClassNode cn) {
        if ((cn.access & Opcodes.ACC_INTERFACE) == 0) {
            return false;
        }
        for (MethodNode mn : cn.methods) {
            if ((mn.access & Opcodes.ACC_SYNTHETIC) != 0 || mn.name.equals("<clinit>")) {
                continue;
            }
            if (!has(mn, "Lorg/spongepowered/asm/mixin/gen/Accessor;") && !has(mn, "Lorg/spongepowered/asm/mixin/gen/Invoker;")) {
                return false;
            }
        }
        return true;
    }

    static boolean has(MethodNode mn, String desc) {
        for (List<AnnotationNode> l : java.util.Arrays.asList(mn.visibleAnnotations, mn.invisibleAnnotations)) {
            if (l != null) {
                for (AnnotationNode a : l) {
                    if (a.desc.equals(desc)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
