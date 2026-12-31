package ee.vance.antimatter.events;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.MethodNode;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Route by proof: which listener guards are proven, and the decisions they give per key. */
class GuardAnalysisTest {
    public static final class Stage {
        public static final Stage A = new Stage("a");
        public static final Stage B = new Stage("b");
        public static final Stage C = new Stage("c");
        public static Stage notFinal = new Stage("nf");
        final String n;

        Stage(String n) {
            this.n = n;
        }

        @Override
        public String toString() {
            return n;
        }
    }

    public static class StageEvent {
        private final Stage stage;

        public StageEvent(Stage s) {
            stage = s;
        }

        public Stage getStage() {
            return stage;
        }

        public boolean isFancy() {
            return false;
        }
    }

    public static class MutableEvent {
        private Stage stage;

        public Stage getStage() {
            return stage;
        }
    }

    /** A subclass that overrides the getter with something that is not a field read. */
    public static class TrickEvent extends StageEvent {
        public TrickEvent() {
            super(Stage.A);
        }

        @Override
        public Stage getStage() {
            return Stage.notFinal;
        }
    }

    public static final class NameEvent {
        private final String name;

        public NameEvent(String n) {
            name = n;
        }

        public String getName() {
            return name;
        }
    }

    public static class Ent {
    }

    public static class Living extends Ent {
    }

    public static class Player extends Living {
    }

    public static class EntEvent {
        private final Ent entity;

        public EntEvent(Ent e) {
            entity = e;
        }

        public Ent getEntity() {
            return entity;
        }
    }

    public static class SubEntEvent extends EntEvent {
        public SubEntEvent(Ent e) {
            super(e);
        }
    }

    /** Covariant getter: javac adds a bridge getEntity()Ent that calls getEntity()Player. */
    public static class PlayerEvent extends EntEvent {
        private final Player player;

        public PlayerEvent(Player p) {
            super(p);
            player = p;
        }

        @Override
        public Player getEntity() {
            return player;
        }
    }

    static final List<Object> SINK = new ArrayList<>();

    @SuppressWarnings("unused")
    public static final class Listeners {
        boolean enabled = true;

        static void onlyA(StageEvent e) {
            if (e.getStage() != Stage.A) {
                return;
            }
            SINK.add("a");
        }

        static void notA(StageEvent e) {
            if (e.getStage() == Stage.A) {
                return;
            }
            SINK.add("not a");
        }

        static void insideB(StageEvent e) {
            if (e.getStage() == Stage.B) {
                SINK.add("b");
            }
        }

        static void aOrB(StageEvent e) {
            if (e.getStage() != Stage.A && e.getStage() != Stage.B) {
                return;
            }
            SINK.add("a or b");
        }

        static void local(StageEvent e) {
            Stage s = e.getStage();
            if (s != Stage.C) {
                return;
            }
            SINK.add(s);
        }

        static void unguarded(StageEvent e) {
            SINK.add(e);
        }

        static void effectFirst(StageEvent e) {
            SINK.add("first");
            if (e.getStage() != Stage.A) {
                return;
            }
            SINK.add("a");
        }

        static void otherCallFirst(StageEvent e) {
            if (!e.isFancy()) {
                return;
            }
            SINK.add("fancy");
        }

        static void notFinalConstant(StageEvent e) {
            if (e.getStage() != Stage.notFinal) {
                return;
            }
            SINK.add("nf");
        }

        static void mutable(MutableEvent e) {
            if (e.getStage() != Stage.A) {
                return;
            }
            SINK.add("m");
        }

        static void name(NameEvent e) {
            if (!e.getName().equals("hud")) {
                return;
            }
            SINK.add("hud");
        }

        static void nameReversed(NameEvent e) {
            if ("hud".equals(e.getName())) {
                SINK.add("hud");
            }
        }

        static void living(EntEvent e) {
            if (e.getEntity() instanceof Living l) {
                SINK.add(l);
            }
        }

        static void notPlayer(EntEvent e) {
            if (!(e.getEntity() instanceof Player)) {
                return;
            }
            SINK.add("p");
        }

        static void nonNull(EntEvent e) {
            if (e.getEntity() == null) {
                return;
            }
            SINK.add("nn");
        }

        void instanceGuard(StageEvent e) {
            if (e.getStage() != Stage.B) {
                return;
            }
            SINK.add(this);
        }

        void readsThis(StageEvent e) {
            if (!enabled) {
                return;
            }
            if (e.getStage() != Stage.B) {
                return;
            }
            SINK.add(this);
        }

        static synchronized void locked(StageEvent e) {
            if (e.getStage() != Stage.A) {
                return;
            }
            SINK.add("l");
        }

        static void loop(StageEvent e) {
            for (int i = 0; i < 3; i++) {
                if (e.getStage() == Stage.A) {
                    return;
                }
            }
            SINK.add("loop");
        }
    }

    @BeforeAll
    static void init() {
        // constants are only read from initialized classes
        assertNotNull(Stage.A);
        assertNotNull(new Listeners());
    }

    private static GuardAnalysis.Result prove(Class<?> type, String name) {
        for (Method m : Listeners.class.getDeclaredMethods()) {
            if (m.getName().equals(name)) {
                return Proofs.prove(type, m);
            }
        }
        throw new IllegalArgumentException(name);
    }

    @Test
    void identityGuards() {
        GuardAnalysis.Result r = prove(StageEvent.class, "onlyA");
        assertNotNull(r);
        assertTrue(r.acts(Stage.A));
        assertFalse(r.acts(Stage.B));
        assertFalse(r.acts(new Stage("custom")));
        assertFalse(r.byClass());

        r = prove(StageEvent.class, "notA");
        assertFalse(r.acts(Stage.A));
        assertTrue(r.acts(Stage.B));
        assertTrue(r.acts(new Stage("custom")));

        r = prove(StageEvent.class, "insideB");
        assertTrue(r.acts(Stage.B));
        assertFalse(r.acts(Stage.A));

        r = prove(StageEvent.class, "aOrB");
        assertTrue(r.acts(Stage.A));
        assertTrue(r.acts(Stage.B));
        assertFalse(r.acts(Stage.C));

        r = prove(StageEvent.class, "local");
        assertTrue(r.acts(Stage.C));
        assertFalse(r.acts(Stage.A));
    }

    @Test
    void sameSelectorForEveryGuard() {
        Object s1 = prove(StageEvent.class, "onlyA").selector();
        Object s2 = prove(StageEvent.class, "insideB").selector();
        assertEquals(s1, s2);
    }

    @Test
    void instanceMethodsAndThis() {
        GuardAnalysis.Result r = prove(StageEvent.class, "instanceGuard");
        assertNotNull(r);
        assertTrue(r.acts(Stage.B));
        assertFalse(r.acts(Stage.C));
        // reading a field of the listener object first: not proven
        assertNull(prove(StageEvent.class, "readsThis"));
    }

    @Test
    void notProven() {
        assertNull(prove(StageEvent.class, "unguarded"));
        assertNull(prove(StageEvent.class, "effectFirst"));
        assertNull(prove(StageEvent.class, "otherCallFirst"));
        assertNull(prove(StageEvent.class, "notFinalConstant"));
        assertNull(prove(MutableEvent.class, "mutable"));
        assertNull(prove(StageEvent.class, "locked"));
        // the posted class overrides the getter with something else
        assertNull(prove(TrickEvent.class, "onlyA"));
    }

    @Test
    void loopIsSafe() {
        GuardAnalysis.Result r = prove(StageEvent.class, "loop");
        // either not proven, or proven with the right answers
        if (r != null) {
            assertFalse(r.acts(Stage.A));
            assertTrue(r.acts(Stage.B));
        }
    }

    @Test
    void equalsGuards() {
        GuardAnalysis.Result r = prove(NameEvent.class, "name");
        assertNotNull(r);
        assertTrue(r.acts("hud"));
        assertTrue(r.acts(new String("hud")));
        assertFalse(r.acts("chat"));
        r = prove(NameEvent.class, "nameReversed");
        assertNotNull(r);
        assertTrue(r.acts("hud"));
        assertFalse(r.acts("chat"));
    }

    @Test
    void instanceofGuards() {
        GuardAnalysis.Result r = prove(EntEvent.class, "living");
        assertNotNull(r);
        assertTrue(r.byClass());
        assertTrue(r.acts(new Living()));
        assertTrue(r.acts(new Player()));
        assertFalse(r.acts(new Ent()));
        assertFalse(r.acts(null));

        r = prove(EntEvent.class, "notPlayer");
        assertTrue(r.acts(new Player()));
        assertFalse(r.acts(new Living()));

        r = prove(EntEvent.class, "nonNull");
        assertFalse(r.acts(null));
        assertTrue(r.acts(new Ent()));
        assertTrue(r.byClass());
    }

    @Test
    void inheritedAndBridgeGetters() {
        GuardAnalysis.Result r = prove(SubEntEvent.class, "living");
        assertNotNull(r);
        assertTrue(r.acts(new Living()));
        // getEntity()Ent on PlayerEvent is a bridge to getEntity()Player, which reads the final player field
        r = prove(PlayerEvent.class, "notPlayer");
        assertNotNull(r);
        assertEquals("player", ((java.lang.reflect.Field) r.selector()).getName());
    }

    /** Kotlin listeners start with a null check of the parameter; it has no effect on a posted event. */
    @Test
    void kotlinNullCheck() {
        MethodNode m = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "onStage", "(" + Type.getDescriptor(StageEvent.class) + ")V", null, null);
        String ev = Type.getInternalName(StageEvent.class);
        String st = Type.getInternalName(Stage.class);
        Label act = new Label();
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitLdcInsn("event");
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "kotlin/jvm/internal/Intrinsics", "checkNotNullParameter", "(Ljava/lang/Object;Ljava/lang/String;)V", false);
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ev, "getStage", "()L" + st + ";", false);
        m.visitFieldInsn(Opcodes.GETSTATIC, st, "B", "L" + st + ";");
        m.visitJumpInsn(Opcodes.IF_ACMPEQ, act);
        m.visitInsn(Opcodes.RETURN);
        m.visitLabel(act);
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Thread", "yield", "()V", false);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(3, 1);
        GuardAnalysis.Result r = GuardAnalysis.analyze(m, new Proofs.Env(StageEvent.class, GuardAnalysisTest.class.getClassLoader()));
        assertNotNull(r);
        assertTrue(r.acts(Stage.B));
        assertFalse(r.acts(Stage.A));
        assertEquals("(SAME b ? ACT : skip)", GuardAnalysis.show(r.tree()));
    }

    /** The decisions match running the listener for real: it adds to SINK exactly when the proof says it acts. */
    @Test
    void decisionsMatchExecution() throws Exception {
        String[] names = {"onlyA", "notA", "insideB", "aOrB", "local"};
        Stage[] keys = {Stage.A, Stage.B, Stage.C, new Stage("x")};
        for (String n : names) {
            GuardAnalysis.Result r = prove(StageEvent.class, n);
            Method m = Listeners.class.getDeclaredMethod(n, StageEvent.class);
            m.setAccessible(true);
            for (Stage k : keys) {
                SINK.clear();
                m.invoke(null, new StageEvent(k));
                assertEquals(!SINK.isEmpty(), r.acts(k), n + " " + k);
            }
        }
    }
}
