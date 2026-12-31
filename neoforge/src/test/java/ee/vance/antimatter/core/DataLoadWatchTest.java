package ee.vance.antimatter.core;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The data pack load rule: a load starts only where vanilla starts one, and a world starts on the newest load.
 * Breaking it swaps NeoForge's and mods' static state under a live world (Neo Tinkers': lava was no melting fuel, and
 * every global loot modifier was gone, after a world list double click started a preload next to the running world).
 */
class DataLoadWatchTest {
    @Test
    void liveWorldOnlyItsOwnServerReloads() {
        assertNull(DataLoadWatch.verdict(true, true, false), "/reload on the server thread");
        assertNotNull(DataLoadWatch.verdict(true, false, true), "client game thread while a world runs (the world list double click)");
        assertNotNull(DataLoadWatch.verdict(true, false, false), "a worker while a world runs");
    }

    @Test
    void noWorldOnlyTheGameThread() {
        assertNull(DataLoadWatch.verdict(false, false, true), "world list, Create New World, data pack screen");
        assertNotNull(DataLoadWatch.verdict(false, false, false), "a preload on a worker");
    }

    @Test
    void worldStartsOnTheNewestLoad() {
        Object world = new Object();
        assertNull(DataLoadWatch.startVerdict(world, world));
        assertNull(DataLoadWatch.startVerdict(world, null));
        assertNotNull(DataLoadWatch.startVerdict(world, new Object()), "a load ran after the world's own");
    }

    /** Vanilla's data pack load entry points. Antimatter itself starts none of them. */
    private static final Set<String> ENTRIES = Set.of(
            "net/minecraft/server/WorldLoader.load",
            "net/minecraft/server/ReloadableServerResources.loadResources",
            "net/minecraft/server/MinecraftServer.reloadResources",
            "net/minecraft/client/gui/screens/worldselection/CreateWorldScreen.openFresh",
            "net/minecraft/client/gui/screens/worldselection/WorldOpenFlows.loadWorldStem",
            "net/minecraft/client/gui/screens/worldselection/WorldOpenFlows.loadWorldDataBlocking");

    @Test
    void antimatterStartsNoDataPackLoad() throws Exception {
        Path root = Path.of(DataLoadWatch.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> found = new ArrayList<>();
        int classes = 0;
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".class"))::iterator) {
                classes++;
                ClassNode cn = read(p);
                for (MethodNode m : cn.methods) {
                    for (AbstractInsnNode i : m.instructions) {
                        if (i instanceof MethodInsnNode mi && ENTRIES.contains(mi.owner + "." + mi.name)) {
                            found.add(cn.name + "." + m.name + " calls " + mi.owner + "." + mi.name);
                        }
                    }
                }
            }
        }
        if (classes < 100) {
            throw new IllegalStateException("only " + classes + " classes under " + root);
        }
        assertEquals(List.of(), found, "Antimatter must not start a data pack load of its own");
    }

    private static ClassNode read(Path p) throws IOException {
        try (InputStream in = Files.newInputStream(p)) {
            ClassNode cn = new ClassNode();
            new ClassReader(in).accept(cn, ClassReader.SKIP_FRAMES);
            return cn;
        }
    }
}
