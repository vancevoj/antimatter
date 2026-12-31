package ee.vance.antimatter.sim;

import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.ClassInfo;

import java.util.List;
import java.util.Set;

/**
 * Generic step-aside test: does a mixin from another mod touch the methods a fast path replaces? A fast path that
 * re-implements a vanilla method body would silently skip another mod's injection into that body, so it stays off
 * when one exists (Lithium, or any other mod). Read once, after the target class is loaded.
 */
public final class ForeignMixins {
    private static final String OURS = "ee.vance.antimatter.";

    private ForeignMixins() {
    }

    /**
     * The first foreign mixin on {@code className} whose injectors, overwrites or merged methods name one of
     * {@code methods} (an empty set means any method), or null when there is none.
     */
    public static String touching(String className, Set<String> methods) {
        return touchingExcept(className, methods, null);
    }

    public static String touchingExcept(String className, Set<String> methods, String compatible) {
        for (IMixinInfo mi : mixinsOf(className)) {
            if (mi.getClassName().startsWith(OURS) || mi.getClassName().equals(compatible)) {
                continue;
            }
            ClassNode cn0 = null;
            try {
                cn0 = ee.vance.antimatter.platform.Names.readable(mi.getClassName(), mi.getClassNode(0));
            } catch (Throwable ignored) {
            }
            if (cn0 != null && accessorsOnly(cn0)) {
                // Accessor and invoker interfaces only expose members; they change no behaviour.
                continue;
            }
            if (methods.isEmpty()) {
                return mi.getClassName();
            }
            ClassNode cn;
            try {
                cn = ee.vance.antimatter.platform.Names.readable(mi.getClassName(), mi.getClassNode(0));
            } catch (Throwable t) {
                return mi.getClassName() + " (unreadable)";
            }
            if (cn == null || cn.methods == null) {
                return mi.getClassName() + " (unreadable)";
            }
            for (MethodNode mn : cn.methods) {
                // A merged or overwritten method with the same name replaces or shadows ours (abstract helpers that
                // only let the mixin call the target's own method change nothing).
                if (methods.contains(mn.name) && !isShadow(mn) && (mn.access & (org.objectweb.asm.Opcodes.ACC_ABSTRACT | org.objectweb.asm.Opcodes.ACC_BRIDGE | org.objectweb.asm.Opcodes.ACC_SYNTHETIC)) == 0) {
                    return mi.getClassName() + "." + mn.name;
                }
                if (names(mn.visibleAnnotations, methods) || names(mn.invisibleAnnotations, methods)) {
                    return mi.getClassName() + "." + mn.name;
                }
            }
        }
        return null;
    }

    /**
     * The first foreign injector on {@code className} that injects into {@code method} at a call to one of
     * {@code calls} (its {@code @At} target names the call), or that overwrites {@code method}; null when none.
     * Used where we only wrap one call inside a method and other mods' injections elsewhere in it are harmless.
     */
    public static String touchingCall(String className, String method, Set<String> calls) {
        for (IMixinInfo mi : mixinsOf(className)) {
            if (mi.getClassName().startsWith(OURS)) {
                continue;
            }
            ClassNode cn;
            try {
                cn = ee.vance.antimatter.platform.Names.readable(mi.getClassName(), mi.getClassNode(0));
            } catch (Throwable t) {
                return mi.getClassName() + " (unreadable)";
            }
            if (cn == null || cn.methods == null) {
                return mi.getClassName() + " (unreadable)";
            }
            for (MethodNode mn : cn.methods) {
                // An ordinary mixin constructor does not replace the target constructor. Check its injectors below.
                if (!"<init>".equals(method) && mn.name.equals(method) && !isShadow(mn)) {
                    return mi.getClassName() + "." + mn.name;
                }
                for (List<AnnotationNode> list : java.util.Arrays.asList(mn.visibleAnnotations, mn.invisibleAnnotations)) {
                    if (list == null) {
                        continue;
                    }
                    for (AnnotationNode a : list) {
                        if (names(List.of(a), Set.of(method)) && atMentions(a, calls)) {
                            return mi.getClassName() + "." + mn.name;
                        }
                    }
                }
            }
        }
        return null;
    }

    /** True when any nested {@code target} value of the annotation mentions one of the names (or is a wildcard). */
    private static boolean atMentions(AnnotationNode a, Set<String> calls) {
        if (a.values == null) {
            return false;
        }
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            String key = String.valueOf(a.values.get(i));
            Object v = a.values.get(i + 1);
            if (v instanceof AnnotationNode inner) {
                if (atMentions(inner, calls)) {
                    return true;
                }
            } else if (v instanceof List<?> l) {
                for (Object o : l) {
                    if (o instanceof AnnotationNode inner ? atMentions(inner, calls) : key.equals("target") && mentionsCall(o, calls)) {
                        return true;
                    }
                }
            } else if (key.equals("target") && mentionsCall(v, calls)) {
                return true;
            }
        }
        return false;
    }

    private static boolean mentionsCall(Object o, Set<String> calls) {
        String s = String.valueOf(o);
        if (s.contains("*")) {
            return true;
        }
        for (String c : calls) {
            if (s.contains(";" + c + "(") || s.contains("." + c + "(") || s.startsWith(c + "(")) {
                return true;
            }
        }
        return false;
    }

    /**
     * A foreign accessor that exposes one of these fields (by its value or by the getter name it derives from it):
     * code elsewhere may then write the structure a cache of ours mirrors. Returns the mixin's name, else null.
     */
    public static String exposing(String className, Set<String> fields) {
        for (IMixinInfo mi : mixinsOf(className)) {
            if (mi.getClassName().startsWith(OURS)) {
                continue;
            }
            ClassNode cn;
            try {
                cn = ee.vance.antimatter.platform.Names.readable(mi.getClassName(), mi.getClassNode(0));
            } catch (Throwable t) {
                return mi.getClassName() + " (unreadable)";
            }
            if (cn == null || cn.methods == null) {
                continue;
            }
            for (MethodNode mn : cn.methods) {
                for (List<AnnotationNode> list : java.util.Arrays.asList(mn.visibleAnnotations, mn.invisibleAnnotations)) {
                    if (list == null) {
                        continue;
                    }
                    for (AnnotationNode a : list) {
                        if (!"Lorg/spongepowered/asm/mixin/gen/Accessor;".equals(a.desc)) {
                            continue;
                        }
                        String target = null;
                        if (a.values != null) {
                            for (int i = 0; i + 1 < a.values.size(); i += 2) {
                                if ("value".equals(a.values.get(i)) && a.values.get(i + 1) instanceof String v && !v.isEmpty()) {
                                    target = v;
                                }
                            }
                        }
                        if (target == null) {
                            String n = mn.name.replaceFirst("^(get|set|is)", "");
                            target = n.isEmpty() ? n : Character.toLowerCase(n.charAt(0)) + n.substring(1);
                        }
                        if (fields.contains(target)) {
                            return mi.getClassName();
                        }
                    }
                }
            }
        }
        return null;
    }

    private static boolean accessorsOnly(ClassNode cn) {
        if ((cn.access & org.objectweb.asm.Opcodes.ACC_INTERFACE) == 0 || cn.methods == null) {
            return false;
        }
        for (MethodNode mn : cn.methods) {
            if ((mn.access & org.objectweb.asm.Opcodes.ACC_SYNTHETIC) != 0 || mn.name.equals("<clinit>")) {
                continue;
            }
            if (!has(mn.visibleAnnotations, "Lorg/spongepowered/asm/mixin/gen/Accessor;")
                    && !has(mn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/gen/Accessor;")
                    && !has(mn.visibleAnnotations, "Lorg/spongepowered/asm/mixin/gen/Invoker;")
                    && !has(mn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/gen/Invoker;")) {
                return false;
            }
        }
        return true;
    }

    private static boolean isShadow(MethodNode mn) {
        return has(mn.visibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")
                || has(mn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;");
    }

    private static boolean has(List<AnnotationNode> list, String desc) {
        if (list != null) {
            for (AnnotationNode a : list) {
                if (a.desc.equals(desc)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** True when an injector annotation's {@code method} (or {@code target}) value names one of the methods. */
    private static boolean names(List<AnnotationNode> list, Set<String> methods) {
        if (list == null) {
            return false;
        }
        for (AnnotationNode a : list) {
            if (a.values == null) {
                continue;
            }
            for (int i = 0; i + 1 < a.values.size(); i += 2) {
                String key = String.valueOf(a.values.get(i));
                if (!key.equals("method") && !key.equals("target")) {
                    continue;
                }
                Object v = a.values.get(i + 1);
                List<?> l = v instanceof List<?> ll ? ll : List.of(v);
                for (Object o : l) {
                    if (wildcard(o)) {
                        if (unrelatedOverloads(o, methods)) continue;
                        // "*" or a regex: it lands in our methods only through its injection points. A call or field
                        // point that names none of our methods (or what their bypassed bodies call) cannot touch them.
                        if (!callOrFieldPoint(a) || atMentions(a, methods)) {
                            return true;
                        }
                    } else if (mentions(o, methods)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // A plain name followed by * selects overloads of that name. A different prefix
    // cannot reach the methods under review. Leave general selectors conservative.
    static boolean unrelatedOverloads(Object selector, Set<String> methods) {
        String ctor = ee.vance.antimatter.core.ForeignPatches.constructorSelector(selector);
        if (ctor != null) {
            // "<init>*" selects constructors only: it reaches none of the named methods under review
            return !methods.isEmpty() && !methods.contains(ctor);
        }
        if (!(selector instanceof String s) || !s.matches("[a-zA-Z_$][a-zA-Z0-9_$]*\\*")) return false;
        String name = s.substring(0, s.length() - 1);
        for (String method : methods) if (method.startsWith(name)) return false;
        return !methods.isEmpty();
    }

    private static boolean wildcard(Object o) {
        if (o instanceof AnnotationNode) {
            return false;
        }
        String s = String.valueOf(o);
        return s.contains("*") || s.startsWith("desc=") || s.startsWith("@");
    }

    /** True when every @At of the injector is an INVOKE, INVOKE_ASSIGN, INVOKE_STRING or FIELD point. */
    private static boolean callOrFieldPoint(AnnotationNode a) {
        boolean any = false;
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            String key = String.valueOf(a.values.get(i));
            if (!key.equals("at")) {
                continue;
            }
            Object v = a.values.get(i + 1);
            List<?> l = v instanceof List<?> ll ? ll : List.of(v);
            for (Object o : l) {
                if (!(o instanceof AnnotationNode at) || at.values == null) {
                    return false;
                }
                String point = null;
                for (int j = 0; j + 1 < at.values.size(); j += 2) {
                    if ("value".equals(at.values.get(j))) {
                        point = String.valueOf(at.values.get(j + 1));
                    }
                }
                if (point == null || !(point.startsWith("INVOKE") || point.equals("FIELD"))) {
                    return false;
                }
                any = true;
            }
        }
        return any;
    }

    private static boolean mentions(Object o, Set<String> methods) {
        if (o instanceof AnnotationNode inner) {
            return names(List.of(inner), methods);
        }
        String s = String.valueOf(o);
        // Selectors look like "name", "name(desc)", "Lowner;name(desc)"; wildcards are handled by names().
        if (wildcard(o)) {
            return true;
        }
        int paren = s.indexOf('(');
        String head = paren >= 0 ? s.substring(0, paren) : s;
        int semi = head.lastIndexOf(';');
        if (semi >= 0) {
            head = head.substring(semi + 1);
        }
        return methods.contains(head);
    }

    @SuppressWarnings("unchecked")
    static Set<IMixinInfo> mixinsOf(String className) {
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
        if (ee.vance.antimatter.core.Solo.alone()) out.removeIf(m -> ee.vance.antimatter.platform.Seam.knownPatch(m.getClassName()));
        return out;
    }
}
