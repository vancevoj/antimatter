package ee.vance.antimatter.sim;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ForeignMixinsTest {
    @Test
    void namedOverloadsAreNotGlobalWildcards() {
        Set<String> methods = Set.of("isFaceFull", "isShapeFullBlock");
        assertTrue(ForeignMixins.unrelatedOverloads("popResource*", methods));
        for (String selector : new String[]{"*", "isFaceFull*", "is*", "a*b", "Lother/Block;is*", "@abc", "desc=foo*"}) {
            assertFalse(ForeignMixins.unrelatedOverloads(selector, methods), selector);
        }
        assertFalse(ForeignMixins.unrelatedOverloads("popResource*", Set.of()));
    }

    @Test
    void constructorSelectorsReachOnlyConstructors() {
        Set<String> methods = Set.of("getFluidState");
        for (String selector : new String[]{"<init>*", "<init>", "<init>(Lnet/minecraft/world/level/Level;)V", "<clinit>"}) {
            assertTrue(ForeignMixins.unrelatedOverloads(selector, methods), selector);
        }
        assertFalse(ForeignMixins.unrelatedOverloads("<init>*", Set.of("<init>", "getFluidState")));
        assertFalse(ForeignMixins.unrelatedOverloads("<init>*", Set.of()));
        assertFalse(ForeignMixins.unrelatedOverloads("<init*", methods));
    }
}
