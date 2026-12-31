package ee.vance.antimatter.gui;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Creative tabs are filled by the game's method for all of them together, never one by one by us: Fabric API and other mods
 * hang work of their own on that method (Fabric API gives every tab its page there), and 0.5.15, which went round it, ended
 * the game when a creative player opened the inventory.
 */
class TabsByTheGameTest {
    @Test
    void noClassOfOursFillsATabByItself() throws Exception {
        Path classes = Path.of(Prewarm.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> found = new ArrayList<>();
        int[] looked = {0};
        try (var all = Files.walk(classes)) {
            for (Path p : (Iterable<Path>) all.filter(f -> f.toString().endsWith(".class"))::iterator) {
                looked[0]++;
                new ClassReader(Files.readAllBytes(p)).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(int access, String in, String desc, String signature, String[] exceptions) {
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(int opcode, String owner, String name, String d, boolean itf) {
                                if (owner.equals("net/minecraft/world/item/CreativeModeTab") && name.equals("buildContents")) found.add(classes.relativize(p) + "." + in);
                            }
                        };
                    }
                }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
        }
        assertTrue(looked[0] > 300, "only " + looked[0] + " classes under " + classes);
        assertEquals(List.of(), found);
    }
}
