package ee.vance.antimatter.boot;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodeScanTest {
    private static final String FIX = "ee/vance/antimatter/boot/scanfix/";

    /** The fixture package plays a mod ("fixmod"); vanilla and the JDK keep their usual owners. */
    private static final Function<String, String> OWNER = n -> n.startsWith(FIX) ? "fixmod"
            : n.startsWith("net/minecraft/") ? "minecraft" : null;

    private static CodeScan scan(Set<String> late) {
        return new CodeScan(OWNER, late, CodeScanTest.class.getClassLoader());
    }

    @Test
    void cleanHandlerPasses() {
        assertNull(scan(Set.of()).scanMethod(FIX + "Clean", "onEvent", null, "clean"));
    }

    @Test
    void deferredReadThroughMethodReferenceIsFound() {
        String hit = scan(Set.of()).scanMethod(FIX + "Dirty", "onEvent", null, "dirty");
        assertNotNull(hit);
        assertTrue(hit.contains("getModelManager"), hit);
    }

    @Test
    void modWithBackgroundListenerIsInDoubt() {
        String hit = scan(Set.of("fixmod")).scanMethod(FIX + "Clean", "onEvent", null, "clean");
        assertNotNull(hit);
        assertTrue(hit.contains("loads resources in the background"), hit);
    }

    @Test
    void abstractCallIsInDoubt() {
        String hit = scan(Set.of()).scanMethod(FIX + "Dirty", "viaAbstract", null, "abstract");
        assertNotNull(hit);
        assertTrue(hit.contains("abstract"), hit);
    }

    @Test
    void lambdasOfTheListenerTypeAreTheRoots() {
        assertNull(scan(Set.of()).scanLambdas(FIX + "Clean", "java/util/function/Consumer", "lambda"));
        // No Consumer lambda in Dirty: every method is read, and one of them reaches the model manager.
        assertNotNull(scan(Set.of()).scanLambdas(FIX + "Dirty", "java/util/function/Consumer", "lambda"));
    }

    @Test
    void wholeClassScanSeesEveryMethod() {
        assertNotNull(scan(Set.of()).scanClass(FIX + "Dirty", "class"));
        assertNull(scan(Set.of()).scanClass(FIX + "Clean", "class"));
    }
}
