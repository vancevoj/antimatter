package ee.vance.antimatter.boot;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Proof step for code that would run earlier than in vanilla: reads the bytecode of the code and of every mod method
 * it can reach, and answers whether any of it can touch state the background part of the first load builds.
 *
 * <p>A method is in doubt (the caller then keeps the vanilla order) when it
 * <ul>
 *   <li>calls or reads models, item, block or entity renderers, block entity renderers or particles, or Minecraft's
 *       getters for them ({@link MixinScan} has the list);</li>
 *   <li>belongs to a mod that loads resources of its own in the background part (its code may read what its listener
 *       has not applied yet);</li>
 *   <li>calls an abstract mod method (the implementation cannot be known from here), or the walk grows past its
 *       budget, or a class cannot be read.</li>
 * </ul>
 * The walk follows calls, lambdas and method references into mod classes, and the static initializer of every mod class
 * the code touches. Vanilla, NeoForge, the JDK and libraries are not walked: calls into them are checked at the call
 * site against the deferred list. Type checks (instanceof, casts, class constants) never count.
 */
public final class CodeScan {
    private static final int BUDGET = 4000;

    /** Mod id that owns a class (internal name), "minecraft", "neoforge" or null for libraries and the JDK. */
    private final Function<String, String> owner;
    /** Mods that load resources in the background part. */
    private final Set<String> lateMods;
    private final ClassLoader loader;
    private final Map<String, ClassNode> classes = new HashMap<>();
    private final Set<String> visited = new HashSet<>();
    private final ArrayDeque<String[]> queue = new ArrayDeque<>();
    private int methods;

    public CodeScan(Function<String, String> owner, Set<String> lateMods, ClassLoader loader) {
        this.owner = owner;
        this.lateMods = lateMods;
        this.loader = loader;
    }

    /** Walks every method of a class (lambdas without a known body, listener objects). Null when clean, else the reason. */
    public String scanClass(String internalName, String why) {
        ClassNode cn = node(internalName);
        if (cn == null) {
            return why + ": class " + internalName + " could not be read";
        }
        for (MethodNode mn : cn.methods) {
            queue.add(new String[]{internalName, mn.name, mn.desc});
        }
        return walk(why);
    }

    /**
     * A lambda or method reference whose object is all we have (a bus listener, a payload handler): the walk starts at
     * the implementation of every lambda of that interface type the creating class makes, or at every method of the class
     * when it makes none.
     */
    public String scanLambdas(String internalName, String samInternal, String why) {
        ClassNode cn = node(internalName);
        if (cn == null) {
            return why + ": class " + internalName + " could not be read";
        }
        boolean any = false;
        for (MethodNode mn : cn.methods) {
            for (AbstractInsnNode insn : mn.instructions) {
                if (insn instanceof InvokeDynamicInsnNode indy && indy.bsm.getOwner().equals("java/lang/invoke/LambdaMetafactory")
                        && indy.desc.endsWith(")L" + samInternal + ";") && indy.bsmArgs.length > 1 && indy.bsmArgs[1] instanceof Handle h) {
                    if (MixinScan.deferred(h.getOwner(), h.getName())) {
                        return why + ": " + h.getOwner() + "." + h.getName() + " in " + cn.name + "." + mn.name;
                    }
                    queue.add(new String[]{h.getOwner(), h.getName(), h.getDesc()});
                    any = true;
                }
            }
        }
        if (!any) {
            return scanClass(internalName, why);
        }
        return walk(why);
    }

    /** Walks the methods of a class with this name (any descriptor when desc is null). */
    public String scanMethod(String internalName, String name, String desc, String why) {
        ClassNode cn = node(internalName);
        if (cn == null) {
            return why + ": class " + internalName + " could not be read";
        }
        boolean any = false;
        for (MethodNode mn : cn.methods) {
            if (mn.name.equals(name) && (desc == null || mn.desc.equals(desc))) {
                queue.add(new String[]{internalName, mn.name, mn.desc});
                any = true;
            }
        }
        if (!any) {
            return why + ": method " + internalName + "." + name + " not found";
        }
        return walk(why);
    }

    /** Walks given methods of an already parsed class (mixin handlers). */
    public String scanMethods(ClassNode cn, List<MethodNode> roots, String why) {
        classes.put(cn.name, cn);
        for (MethodNode mn : roots) {
            queue.add(new String[]{cn.name, mn.name, mn.desc});
        }
        return walk(why);
    }

    private String walk(String why) {
        while (!queue.isEmpty()) {
            String[] m = queue.poll();
            String key = m[0] + "." + m[1] + m[2];
            if (!visited.add(key)) {
                continue;
            }
            if (++methods > BUDGET) {
                return why + ": more than " + BUDGET + " methods reachable, not proven";
            }
            String mod = owner.apply(m[0]);
            if (mod != null && lateMods.contains(mod)) {
                return why + ": reaches " + m[0].replace('/', '.') + " of mod " + mod + ", which loads resources in the background";
            }
            ClassNode cn = node(m[0]);
            if (cn == null) {
                return why + ": class " + m[0] + " could not be read";
            }
            MethodNode mn = find(cn, m[1], m[2]);
            if (mn == null && m[1].equals("<clinit>")) {
                continue;
            }
            if (mn == null) {
                // Inherited: walk up through mod classes; a vanilla or library super class ends the search.
                String sup = cn.superName;
                if (sup != null && isMod(sup)) {
                    queue.add(new String[]{sup, m[1], m[2]});
                }
                continue;
            }
            if ((mn.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                return why + ": calls abstract " + m[0].replace('/', '.') + "." + m[1] + ", implementation unknown";
            }
            String hit = insns(cn, mn);
            if (hit != null) {
                return why + ": " + hit;
            }
        }
        return null;
    }

    private String insns(ClassNode cn, MethodNode mn) {
        for (AbstractInsnNode insn : mn.instructions) {
            if (insn instanceof MethodInsnNode mi) {
                if (MixinScan.deferred(mi.owner, mi.name)) {
                    return mi.owner + "." + mi.name + " in " + cn.name + "." + mn.name;
                }
                follow(mi.owner, mi.name, mi.desc);
            } else if (insn instanceof FieldInsnNode fi) {
                if (MixinScan.deferred(fi.owner, fi.name)) {
                    return fi.owner + "." + fi.name + " in " + cn.name + "." + mn.name;
                }
                if ((fi.getOpcode() == Opcodes.GETSTATIC || fi.getOpcode() == Opcodes.PUTSTATIC) && isMod(fi.owner)) {
                    queue.add(new String[]{fi.owner, "<clinit>", "()V"});
                }
            } else if (insn instanceof InvokeDynamicInsnNode indy) {
                for (Object a : indy.bsmArgs) {
                    if (a instanceof Handle h) {
                        if (MixinScan.deferred(h.getOwner(), h.getName())) {
                            return h.getOwner() + "." + h.getName() + " in " + cn.name + "." + mn.name;
                        }
                        follow(h.getOwner(), h.getName(), h.getDesc());
                    }
                }
            } else if (insn instanceof TypeInsnNode ti && ti.getOpcode() == Opcodes.NEW && isMod(ti.desc)) {
                queue.add(new String[]{ti.desc, "<clinit>", "()V"});
            }
        }
        return null;
    }

    private void follow(String ownerName, String name, String desc) {
        if (ownerName.startsWith("[") || !isMod(ownerName)) {
            return;
        }
        queue.add(new String[]{ownerName, name, desc});
        if (!name.equals("<clinit>")) {
            queue.add(new String[]{ownerName, "<clinit>", "()V"});
        }
    }

    private boolean isMod(String internalName) {
        String o = owner.apply(internalName);
        return o != null && !o.equals("minecraft") && !o.equals("neoforge");
    }

    private static MethodNode find(ClassNode cn, String name, String desc) {
        for (MethodNode mn : cn.methods) {
            if (mn.name.equals(name) && mn.desc.equals(desc)) {
                return mn;
            }
        }
        return null;
    }

    private ClassNode node(String internalName) {
        if (classes.containsKey(internalName)) {
            return classes.get(internalName);
        }
        ClassNode cn = null;
        try (InputStream in = loader.getResourceAsStream(internalName + ".class")) {
            if (in != null) {
                cn = new ClassNode();
                new ClassReader(in.readAllBytes()).accept(cn, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
        } catch (Throwable t) {
            cn = null;
        }
        classes.put(internalName, cn);
        return cn;
    }
}
