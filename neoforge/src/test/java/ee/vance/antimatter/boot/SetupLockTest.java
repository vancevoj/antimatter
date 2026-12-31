package ee.vance.antimatter.boot;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetupLockTest {
    @BeforeEach
    @AfterEach
    void reset() {
        SetupLock.resetForTest();
    }

    /**
     * The crash shape: many threads putting into one fastutil open hash map (the type of EntityRenderers' map) at once.
     * Through the lock every entry lands and nothing throws.
     */
    @Test
    void guardedWritesFromManyThreadsKeepTheMap() throws Exception {
        Map<Integer, Integer> map = new Object2ObjectOpenHashMap<>();
        int threads = 16;
        int each = 4000;
        CountDownLatch go = new CountDownLatch(1);
        List<Thread> ts = new ArrayList<>();
        List<Throwable> failures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            int base = t * each;
            Thread th = new Thread(() -> {
                try {
                    go.await();
                    for (int i = 0; i < each; i++) {
                        boolean held = SetupLock.enter(SetupLock.Site.ENTITY_RENDERERS);
                        try {
                            map.put(base + i, i);
                        } finally {
                            if (held) {
                                SetupLock.exit();
                            }
                        }
                    }
                } catch (Throwable e) {
                    synchronized (failures) {
                        failures.add(e);
                    }
                }
            });
            th.start();
            ts.add(th);
        }
        go.countDown();
        for (Thread th : ts) {
            th.join();
        }
        assertTrue(failures.isEmpty(), "a guarded write threw: " + failures);
        assertEquals(threads * each, map.size());
        assertEquals(threads * each, SetupLock.calls(SetupLock.Site.ENTITY_RENDERERS));
    }

    /** A write that arrives while another thread writes waits for it, and is counted as a race that was avoided. */
    @Test
    void aSecondWriterWaitsAndIsCounted() throws Exception {
        assertTrue(SetupLock.enter(SetupLock.Site.DISPENSER));
        Thread other = new Thread(() -> {
            boolean held = SetupLock.enter(SetupLock.Site.FLAMMABLE);
            if (held) {
                SetupLock.exit();
            }
        });
        other.start();
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (SetupLock.waited(SetupLock.Site.FLAMMABLE) == 0 && System.nanoTime() < until) {
            Thread.onSpinWait();
        }
        assertEquals(1, SetupLock.waited(SetupLock.Site.FLAMMABLE));
        assertTrue(other.isAlive(), "the second writer ran during the first one's write");
        SetupLock.exit();
        other.join(5000);
        assertFalse(other.isAlive());
        assertEquals(0, SetupLock.gaveUp());
        assertTrue(SetupLock.summary().contains("1 of them arrived during another thread's write"), SetupLock.summary());
    }

    /** Nested guarded writes on one thread (a register that calls another one) never wait on themselves. */
    @Test
    void reentrant() {
        assertTrue(SetupLock.enter(SetupLock.Site.PARTICLE_PROVIDERS));
        assertTrue(SetupLock.enter(SetupLock.Site.PARTICLE_PROVIDERS));
        assertTrue(SetupLock.heldByCurrentThread());
        SetupLock.exit();
        SetupLock.exit();
        assertFalse(SetupLock.heldByCurrentThread());
        assertEquals(0, SetupLock.waited(SetupLock.Site.PARTICLE_PROVIDERS));
    }

    /** A holder that never lets go (a deadlock through foreign code inside a write): the waiter runs unguarded, as vanilla. */
    @Test
    void aStuckHolderIsGivenUpOn() throws Exception {
        SetupLock.timeoutForTest(TimeUnit.MILLISECONDS.toNanos(50));
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = new Thread(() -> {
            SetupLock.enter(SetupLock.Site.GAME_RULES);
            holding.countDown();
            try {
                release.await();
            } catch (InterruptedException ignored) {
            }
            SetupLock.exit();
        });
        holder.start();
        holding.await();
        assertFalse(SetupLock.enter(SetupLock.Site.WOOD_TYPES), "the waiter must run without the lock after the timeout");
        assertEquals(1, SetupLock.gaveUp());
        release.countDown();
        holder.join(5000);
    }

    /**
     * Every hook in mixin.setuplock is require = 0 (one missing registry must not switch the others off), so a target
     * that does not exist in this NeoForge build would silently guard nothing. Each must resolve, as a method with the
     * same static-ness as its handler, and each handler must pass the arguments through in order.
     */
    @Test
    void everyHookTargetExists() throws Exception {
        URL url = SetupLockTest.class.getClassLoader().getResource("ee/vance/antimatter/mixin/setuplock");
        Path dir = Path.of(url.toURI());
        int hooks = 0;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".class"))::iterator) {
                ClassNode mixin = read(Files.newInputStream(f));
                String target = null;
                for (AnnotationNode a : mixin.invisibleAnnotations == null ? List.<AnnotationNode>of() : mixin.invisibleAnnotations) {
                    if (a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")) {
                        target = ((Type) ((List<?>) value(a, "value")).get(0)).getInternalName();
                    }
                }
                assertTrue(target != null, "no @Mixin target in " + f);
                ClassNode owner = read(SetupLockTest.class.getClassLoader().getResourceAsStream(target + ".class"));
                for (MethodNode h : mixin.methods) {
                    AnnotationNode wrap = annotation(h, "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;");
                    if (wrap == null) {
                        continue;
                    }
                    String sel = (String) ((List<?>) value(wrap, "method")).get(0);
                    String name = sel.substring(0, sel.indexOf('('));
                    String desc = sel.substring(sel.indexOf('('));
                    MethodNode m = owner.methods.stream().filter(x -> x.name.equals(name) && x.desc.equals(desc)).findFirst().orElse(null);
                    assertTrue(m != null, target + "." + sel + " does not exist (" + mixin.name + ")");
                    assertEquals((m.access & 8) != 0, (h.access & 8) != 0, "static-ness differs for " + sel);
                    Type[] targetArgs = Type.getArgumentTypes(m.desc);
                    Type[] handlerArgs = Type.getArgumentTypes(h.desc);
                    assertEquals(targetArgs.length + 1, handlerArgs.length, "handler arguments for " + sel);
                    for (int i = 0; i < targetArgs.length; i++) {
                        assertEquals(targetArgs[i], handlerArgs[i], "argument " + i + " of " + sel);
                    }
                    assertEquals(Type.getReturnType(m.desc), Type.getReturnType(h.desc), "return type of " + sel);
                    hooks++;
                }
            }
        }
        assertEquals(18, hooks, "hook count changed: update this test and SetupLock's site list together");
    }

    private static ClassNode read(InputStream in) throws Exception {
        try (in) {
            ClassNode n = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(n, ClassReader.SKIP_CODE);
            return n;
        }
    }

    private static AnnotationNode annotation(MethodNode m, String desc) {
        for (List<AnnotationNode> list : List.of(
                m.visibleAnnotations == null ? List.<AnnotationNode>of() : m.visibleAnnotations,
                m.invisibleAnnotations == null ? List.<AnnotationNode>of() : m.invisibleAnnotations)) {
            for (AnnotationNode a : list) {
                if (a.desc.equals(desc)) {
                    return a;
                }
            }
        }
        return null;
    }

    private static Object value(AnnotationNode a, String key) {
        for (int i = 0; i < a.values.size(); i += 2) {
            if (a.values.get(i).equals(key)) {
                return a.values.get(i + 1);
            }
        }
        return null;
    }
}
