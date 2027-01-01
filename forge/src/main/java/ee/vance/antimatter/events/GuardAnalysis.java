package ee.vance.antimatter.events;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * Proves, from a listener method's bytecode, for which event keys it returns before doing anything.
 *
 * <p>The method is walked from its first instruction along every branch. Allowed on the way: loads and stores of
 * locals, reading one key from the event through a pure getter of a final field ({@link Env#getter}), static final
 * constants of initialized classes, and tests of that key against constants (identity, a pure {@code equals},
 * {@code instanceof}, null). A branch that reaches a plain {@code return} through only those does nothing; any other
 * instruction means the listener acts. The result is a small decision tree over the key; anything the walk cannot
 * follow (other calls, field reads, arithmetic, loops, a second key) counts as "acts", so the tree is only ever
 * too generous, never too strict.
 */
public final class GuardAnalysis {
    /** Instructions walked per branch before giving up (guards are a handful). */
    static final int BUDGET = 48;
    /** Tree nodes per method before giving up. */
    static final int MAX_NODES = 32;

    /** What the walk may ask about the world. Answers must not load or initialize classes. */
    public interface Env {
        /**
         * A no-argument call on the event object: the selector (any object that identifies the getter, compared
         * with {@code equals}) when it is a pure getter of a final field on the posted event class, else null.
         */
        Object getter(String owner, String name, String desc);

        /** The value of a static final field of an already initialized class, or {@link #NO}. */
        Object constant(String owner, String name, String desc);

        /**
         * Whether {@code a.equals(b)} between a key from {@code selector} and {@code constant} is pure and symmetric
         * (a final class with a field-only equals, or a class without its own equals, which is identity).
         */
        boolean pureEquals(Object selector, Object constant);
    }

    public static final Object NO = new Object() {
        @Override
        public String toString() {
            return "NO";
        }
    };

    /** Decision tree over the key. */
    public sealed interface Node permits Leaf, Test {
    }

    public record Leaf(boolean acts) implements Node {
    }

    public enum Kind {
        /** key == constant */
        SAME,
        /** constant.equals(key), pure and symmetric */
        EQUALS,
        /** key instanceof the class named (internal name) */
        INSTANCE,
        /** key == null */
        NULL
    }

    public record Test(Kind kind, Object value, Node yes, Node no) implements Node {
    }

    /** A proof: the selector the tree reads, and the tree. */
    public record Result(Object selector, Node tree) {
        /** Whether only the key's class (and null) matter, so decisions can be cached per class. */
        public boolean byClass() {
            return onlyClassTests(tree);
        }

        public boolean acts(Object key) {
            return GuardAnalysis.acts(tree, key);
        }

        /** True when the tree skips for some key (otherwise the proof is worthless). */
        public boolean skipsSome() {
            return hasSkip(tree);
        }
    }

    private static final Leaf ACTS = new Leaf(true);
    private static final Leaf SKIP = new Leaf(false);

    private GuardAnalysis() {
    }

    /** Proof for a listener method taking the event as its only parameter, or null. */
    public static Result analyze(MethodNode m, Env env) {
        if ((m.access & (Opcodes.ACC_SYNCHRONIZED | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0 || m.instructions.size() == 0) {
            return null;
        }
        Type[] args = Type.getArgumentTypes(m.desc);
        if (args.length != 1 || Type.getReturnType(m.desc) != Type.VOID_TYPE) {
            return null;
        }
        boolean isStatic = (m.access & Opcodes.ACC_STATIC) != 0;
        Walk w = new Walk(m.instructions, env);
        Val[] locals = new Val[Math.max(m.maxLocals, 2) + 1];
        Arrays.fill(locals, Val.UNKNOWN);
        if (!isStatic) {
            locals[0] = Val.THIS;
        }
        locals[isStatic ? 0 : 1] = Val.EVENT;
        Node tree;
        try {
            tree = w.run(first(m.instructions), locals, new ArrayDeque<>(), BUDGET);
        } catch (TooBig e) {
            return null;
        }
        if (w.selector == null || !hasSkip(tree)) {
            return null;
        }
        return new Result(w.selector, simplify(tree));
    }

    public static boolean acts(Node n, Object key) {
        while (n instanceof Test t) {
            boolean r = switch (t.kind) {
                case SAME -> key == t.value;
                case EQUALS -> t.value.equals(key);
                case INSTANCE -> key != null && isInstance(key.getClass(), (String) t.value);
                case NULL -> key == null;
            };
            n = r ? t.yes : t.no;
        }
        return ((Leaf) n).acts;
    }

    /** {@code instanceof} by internal name, without loading the named class. */
    public static boolean isInstance(Class<?> c, String internalName) {
        String name = internalName.replace('/', '.');
        ArrayDeque<Class<?>> todo = new ArrayDeque<>();
        todo.add(c);
        while (!todo.isEmpty()) {
            Class<?> k = todo.poll();
            if (k.getName().equals(name)) {
                return true;
            }
            if (k.getSuperclass() != null) {
                todo.add(k.getSuperclass());
            }
            todo.addAll(Arrays.asList(k.getInterfaces()));
        }
        return false;
    }

    static boolean onlyClassTests(Node n) {
        if (n instanceof Test t) {
            return (t.kind == Kind.INSTANCE || t.kind == Kind.NULL) && onlyClassTests(t.yes) && onlyClassTests(t.no);
        }
        return true;
    }

    static boolean hasSkip(Node n) {
        if (n instanceof Test t) {
            return hasSkip(t.yes) || hasSkip(t.no);
        }
        return !((Leaf) n).acts;
    }

    static Node simplify(Node n) {
        if (n instanceof Test t) {
            Node y = simplify(t.yes);
            Node no = simplify(t.no);
            if (y instanceof Leaf a && no instanceof Leaf b && a.acts == b.acts) {
                return a;
            }
            return new Test(t.kind, t.value, y, no);
        }
        return n;
    }

    private static AbstractInsnNode first(InsnList l) {
        return l.getFirst();
    }

    private static final class TooBig extends RuntimeException {
        TooBig() {
            super(null, null, false, false);
        }
    }

    /** Abstract values on the walk. */
    private record Val(int kind, Object value) {
        static final int K_UNKNOWN = 0, K_THIS = 1, K_EVENT = 2, K_KEY = 3, K_CONST = 4, K_BOOL = 5;
        static final Val UNKNOWN = new Val(K_UNKNOWN, null);
        static final Val THIS = new Val(K_THIS, null);
        static final Val EVENT = new Val(K_EVENT, null);
        static final Val KEY = new Val(K_KEY, null);
    }

    private static final class Walk {
        final InsnList code;
        final Env env;
        Object selector;
        int nodes;

        Walk(InsnList code, Env env) {
            this.code = code;
            this.env = env;
        }

        Node test(Kind k, Object v, Node yes, Node no) {
            if (++nodes > MAX_NODES) {
                throw new TooBig();
            }
            return new Test(k, v, yes, no);
        }

        Node run(AbstractInsnNode at, Val[] locals, ArrayDeque<Val> stack, int budget) {
            locals = locals.clone();
            stack = new ArrayDeque<>(stack);
            AbstractInsnNode i = at;
            while (i != null) {
                if (i.getOpcode() < 0) {
                    i = i.getNext();
                    continue;
                }
                if (--budget < 0) {
                    return ACTS;
                }
                int op = i.getOpcode();
                switch (op) {
                    case Opcodes.NOP -> {
                    }
                    case Opcodes.ALOAD -> stack.push(local(locals, ((VarInsnNode) i).var));
                    case Opcodes.ASTORE -> {
                        int v = ((VarInsnNode) i).var;
                        if (v >= locals.length || stack.isEmpty()) {
                            return ACTS;
                        }
                        locals[v] = stack.pop();
                    }
                    case Opcodes.ACONST_NULL -> stack.push(new Val(Val.K_CONST, null));
                    case Opcodes.POP -> {
                        if (stack.isEmpty()) {
                            return ACTS;
                        }
                        stack.pop();
                    }
                    case Opcodes.DUP -> {
                        if (stack.isEmpty()) {
                            return ACTS;
                        }
                        stack.push(stack.peek());
                    }
                    case Opcodes.GETSTATIC -> {
                        FieldInsnNode f = (FieldInsnNode) i;
                        if (f.desc.length() < 2 || (f.desc.charAt(0) != 'L' && f.desc.charAt(0) != '[')) {
                            return ACTS;
                        }
                        Object c = env.constant(f.owner, f.name, f.desc);
                        if (c == NO) {
                            return ACTS;
                        }
                        stack.push(new Val(Val.K_CONST, c));
                    }
                    case Opcodes.INVOKEVIRTUAL, Opcodes.INVOKEINTERFACE -> {
                        MethodInsnNode mi = (MethodInsnNode) i;
                        if (mi.desc.startsWith("()L") && !stack.isEmpty() && stack.peek().kind == Val.K_EVENT) {
                            Object sel = env.getter(mi.owner, mi.name, mi.desc);
                            if (sel == null || (selector != null && !selector.equals(sel))) {
                                return ACTS;
                            }
                            selector = sel;
                            stack.pop();
                            stack.push(Val.KEY);
                        } else if (mi.name.equals("equals") && mi.desc.equals("(Ljava/lang/Object;)Z") && stack.size() >= 2) {
                            Val b = stack.pop();
                            Val a = stack.pop();
                            Val c = a.kind == Val.K_CONST ? a : b;
                            Val k = a.kind == Val.K_KEY ? a : b;
                            if (c.kind != Val.K_CONST || k.kind != Val.K_KEY || c.value == null || !env.pureEquals(selector, c.value)) {
                                return ACTS;
                            }
                            stack.push(new Val(Val.K_BOOL, new Object[]{Kind.EQUALS, c.value}));
                        } else {
                            return ACTS;
                        }
                    }
                    case Opcodes.LDC -> {
                        Object c = ((LdcInsnNode) i).cst;
                        if (!(c instanceof String)) {
                            return ACTS;
                        }
                        stack.push(new Val(Val.K_CONST, c));
                    }
                    case Opcodes.INVOKESTATIC -> {
                        // Kotlin's parameter null check on the event (never null when posted): no effect
                        MethodInsnNode mi = (MethodInsnNode) i;
                        if (!mi.owner.equals("kotlin/jvm/internal/Intrinsics") || !mi.name.equals("checkNotNullParameter")
                                || !mi.desc.equals("(Ljava/lang/Object;Ljava/lang/String;)V") || stack.size() < 2) {
                            return ACTS;
                        }
                        Val msg = stack.pop();
                        Val ev = stack.pop();
                        if (ev.kind != Val.K_EVENT || msg.kind != Val.K_CONST) {
                            return ACTS;
                        }
                    }
                    case Opcodes.INSTANCEOF -> {
                        if (stack.isEmpty() || stack.peek().kind != Val.K_KEY) {
                            return ACTS;
                        }
                        stack.pop();
                        String type = ((TypeInsnNode) i).desc;
                        if (type.startsWith("[")) {
                            return ACTS;
                        }
                        stack.push(new Val(Val.K_BOOL, new Object[]{Kind.INSTANCE, type}));
                    }
                    case Opcodes.IFEQ, Opcodes.IFNE -> {
                        if (stack.isEmpty() || stack.peek().kind != Val.K_BOOL) {
                            return ACTS;
                        }
                        Object[] t = (Object[]) stack.pop().value;
                        AbstractInsnNode jump = ((JumpInsnNode) i).label;
                        AbstractInsnNode fall = i.getNext();
                        // IFEQ jumps when the test is false, IFNE when it is true
                        Node whenTrue = run(op == Opcodes.IFNE ? jump : fall, locals, stack, budget);
                        Node whenFalse = run(op == Opcodes.IFNE ? fall : jump, locals, stack, budget);
                        return test((Kind) t[0], t[1], whenTrue, whenFalse);
                    }
                    case Opcodes.IF_ACMPEQ, Opcodes.IF_ACMPNE -> {
                        if (stack.size() < 2) {
                            return ACTS;
                        }
                        Val b = stack.pop();
                        Val a = stack.pop();
                        AbstractInsnNode jump = ((JumpInsnNode) i).label;
                        AbstractInsnNode fall = i.getNext();
                        AbstractInsnNode same = op == Opcodes.IF_ACMPEQ ? jump : fall;
                        AbstractInsnNode differ = op == Opcodes.IF_ACMPEQ ? fall : jump;
                        if (a.kind == Val.K_CONST && b.kind == Val.K_CONST) {
                            i = a.value == b.value ? same : differ;
                            continue;
                        }
                        Val c = a.kind == Val.K_CONST ? a : b;
                        Val k = a.kind == Val.K_KEY ? a : b;
                        if (c.kind != Val.K_CONST || k.kind != Val.K_KEY) {
                            return ACTS;
                        }
                        Node y = run(same, locals, stack, budget);
                        Node n = run(differ, locals, stack, budget);
                        return c.value == null ? test(Kind.NULL, null, y, n) : test(Kind.SAME, c.value, y, n);
                    }
                    case Opcodes.IFNULL, Opcodes.IFNONNULL -> {
                        if (stack.isEmpty()) {
                            return ACTS;
                        }
                        Val a = stack.pop();
                        AbstractInsnNode jump = ((JumpInsnNode) i).label;
                        AbstractInsnNode fall = i.getNext();
                        AbstractInsnNode isNull = op == Opcodes.IFNULL ? jump : fall;
                        AbstractInsnNode nonNull = op == Opcodes.IFNULL ? fall : jump;
                        if (a.kind == Val.K_CONST) {
                            i = a.value == null ? isNull : nonNull;
                            continue;
                        }
                        if (a.kind != Val.K_KEY) {
                            return ACTS;
                        }
                        Node y = run(isNull, locals, stack, budget);
                        Node n = run(nonNull, locals, stack, budget);
                        return test(Kind.NULL, null, y, n);
                    }
                    case Opcodes.GOTO -> {
                        i = ((JumpInsnNode) i).label;
                        continue;
                    }
                    case Opcodes.RETURN -> {
                        return SKIP;
                    }
                    default -> {
                        return ACTS;
                    }
                }
                i = i.getNext();
            }
            return ACTS;
        }

        private static Val local(Val[] locals, int v) {
            return v < locals.length ? locals[v] : Val.UNKNOWN;
        }
    }

    /** Readable tree, for logs and tests. */
    public static String show(Node n) {
        if (n instanceof Test t) {
            String v = t.kind == Kind.INSTANCE ? (String) t.value : t.kind == Kind.NULL ? "null" : String.valueOf(t.value);
            return "(" + t.kind + " " + v + " ? " + show(t.yes) + " : " + show(t.no) + ")";
        }
        return ((Leaf) n).acts ? "ACT" : "skip";
    }
}
