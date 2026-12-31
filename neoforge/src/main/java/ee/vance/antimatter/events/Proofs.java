package ee.vance.antimatter.events;

import ee.vance.antimatter.boot.MixinScan;
import ee.vance.antimatter.core.ForeignPatches;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The live world behind {@link GuardAnalysis.Env}: listener and event bytecode from the class files, getters
 * resolved on the posted event class the way the JVM would dispatch them, constants read from initialized classes
 * only (nothing is ever loaded or initialized for a proof). Any class a mod mixes into is not proven.
 */
final class Proofs {
    private static final sun.misc.Unsafe UNSAFE = unsafe();
    private static final Map<Class<?>, Object> NODES = new ConcurrentHashMap<>();
    private static volatile Boolean rlEqualsClean;

    private Proofs() {
    }

    /** A proof for listener method {@code m} on events of exactly class {@code type}, or null. */
    static GuardAnalysis.Result prove(Class<?> type, Method m) {
        try {
            if (UNSAFE == null || m.getParameterCount() != 1 || !m.getParameterTypes()[0].isAssignableFrom(type) || touched(m.getDeclaringClass())
                    || touched(type)) {
                return null;
            }
            MethodNode mn = node(m.getDeclaringClass(), m.getName(), Type.getMethodDescriptor(m));
            if (mn == null) {
                return null;
            }
            ClassLoader loader = m.getDeclaringClass().getClassLoader();
            return GuardAnalysis.analyze(mn, new Env(type, loader));
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean touched(Class<?> c) {
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            if (!MixinScan.mixinsOf(k.getName()).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    static final class Env implements GuardAnalysis.Env {
        final Class<?> type;
        final ClassLoader loader;

        Env(Class<?> type, ClassLoader loader) {
            this.type = type;
            this.loader = loader;
        }

        @Override
        public Object getter(String owner, String name, String desc) {
            return pureField(type, name, desc, 3);
        }

        @Override
        public Object constant(String owner, String name, String desc) {
            try {
                Class<?> c = Class.forName(owner.replace('/', '.'), false, loader);
                if (UNSAFE.shouldBeInitialized(c)) {
                    return GuardAnalysis.NO;
                }
                Field f = c.getDeclaredField(name);
                int mod = f.getModifiers();
                if (!Modifier.isStatic(mod) || !Modifier.isFinal(mod) || !Type.getDescriptor(f.getType()).equals(desc) || f.getType().isPrimitive()) {
                    return GuardAnalysis.NO;
                }
                @SuppressWarnings("deprecation")
                Object v = UNSAFE.getObject(UNSAFE.staticFieldBase(f), UNSAFE.staticFieldOffset(f));
                return v;
            } catch (Throwable t) {
                return GuardAnalysis.NO;
            }
        }

        @Override
        public boolean pureEquals(Object selector, Object constant) {
            if (!(selector instanceof Field f)) {
                return false;
            }
            Class<?> t = f.getType();
            if (!Modifier.isFinal(t.getModifiers()) || constant.getClass() != t) {
                return false;
            }
            if (t == String.class) {
                return true;
            }
            if (t.getName().equals("net.minecraft.resources.ResourceLocation")) {
                return rlClean();
            }
            try {
                return t.getMethod("equals", Object.class).getDeclaringClass() == Object.class;
            } catch (NoSuchMethodException e) {
                return false;
            }
        }
    }

    /** ResourceLocation.equals compares namespace and path; only if no other mod mixes into it. */
    private static boolean rlClean() {
        Boolean b = rlEqualsClean;
        if (b == null) {
            b = ForeignPatches.touching("net/minecraft/resources/ResourceLocation", "equals") == null;
            rlEqualsClean = b;
        }
        return b;
    }

    /**
     * The final instance field a no-argument method returns, resolved on {@code type} as virtual dispatch would:
     * {@code return this.f;} or a bridge {@code return this.g();} to such a getter. Null when it is anything else.
     */
    static Field pureField(Class<?> type, String name, String desc, int depth) {
        if (depth <= 0) {
            return null;
        }
        Method m = virtual(type, name, desc);
        if (m == null) {
            return null;
        }
        Class<?> d = m.getDeclaringClass();
        if (touched(d)) {
            return null;
        }
        MethodNode mn = node(d, name, desc);
        if (mn == null || (mn.access & (Opcodes.ACC_SYNCHRONIZED | Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
            return null;
        }
        List<AbstractInsnNode> code = new ArrayList<>();
        for (AbstractInsnNode i : mn.instructions) {
            if (i.getOpcode() >= 0) {
                code.add(i);
            }
        }
        if (code.size() == 3 && code.get(0) instanceof VarInsnNode v && v.getOpcode() == Opcodes.ALOAD && v.var == 0
                && code.get(1) instanceof FieldInsnNode fi && fi.getOpcode() == Opcodes.GETFIELD && code.get(2).getOpcode() == Opcodes.ARETURN) {
            try {
                Class<?> owner = Class.forName(fi.owner.replace('/', '.'), false, d.getClassLoader());
                if (!owner.isAssignableFrom(type)) {
                    return null;
                }
                Field f = owner.getDeclaredField(fi.name);
                int mod = f.getModifiers();
                return Modifier.isFinal(mod) && !Modifier.isStatic(mod) && Type.getDescriptor(f.getType()).equals(fi.desc) ? f : null;
            } catch (Throwable t) {
                return null;
            }
        }
        int k = 0;
        if (code.size() >= 3 && code.get(0) instanceof VarInsnNode v && v.getOpcode() == Opcodes.ALOAD && v.var == 0
                && code.get(1) instanceof MethodInsnNode mi && mi.getOpcode() == Opcodes.INVOKEVIRTUAL && mi.desc.startsWith("()L")) {
            k = 2;
            if (code.size() == 4 && code.get(2).getOpcode() == Opcodes.CHECKCAST) {
                k = 3;
            }
            if (code.size() == k + 1 && code.get(k).getOpcode() == Opcodes.ARETURN) {
                return pureField(type, mi.name, mi.desc, depth - 1);
            }
        }
        return null;
    }

    /** The method a virtual call {@code name desc} on an object of exactly {@code type} runs. */
    static Method virtual(Class<?> type, String name, String desc) {
        for (Class<?> k = type; k != null; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == 0 && !Modifier.isPrivate(m.getModifiers()) && Type.getMethodDescriptor(m).equals(desc)) {
                    return Modifier.isAbstract(m.getModifiers()) || Modifier.isStatic(m.getModifiers()) ? null : m;
                }
            }
        }
        return null;
    }

    static MethodNode node(Class<?> c, String name, String desc) {
        Object o = NODES.computeIfAbsent(c, Proofs::read);
        if (!(o instanceof ClassNode cn)) {
            return null;
        }
        for (MethodNode mn : cn.methods) {
            if (mn.name.equals(name) && mn.desc.equals(desc)) {
                return mn;
            }
        }
        return null;
    }

    private static Object read(Class<?> c) {
        String res = c.getName().replace('.', '/') + ".class";
        try (InputStream in = c.getClassLoader() == null ? null : c.getClassLoader().getResourceAsStream(res)) {
            if (in == null) {
                return Boolean.FALSE;
            }
            ClassNode cn = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(cn, ClassReader.SKIP_FRAMES);
            return cn;
        } catch (Throwable t) {
            return Boolean.FALSE;
        }
    }

    private static sun.misc.Unsafe unsafe() {
        try {
            Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            return (sun.misc.Unsafe) f.get(null);
        } catch (Throwable t) {
            return null;
        }
    }
}
