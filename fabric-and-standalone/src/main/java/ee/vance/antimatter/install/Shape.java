package ee.vance.antimatter.install;

import org.objectweb.asm.tree.ClassNode;

import java.util.Set;

/** Changes to the game's classes that rules cannot say. The version the shared source is written for needs none. */
final class Shape {
    static final Set<String> CLASSES = Set.of();

    private Shape() {
    }

    static void change(ClassNode c) {
    }
}
