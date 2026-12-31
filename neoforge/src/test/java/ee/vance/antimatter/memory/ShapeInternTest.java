package ee.vance.antimatter.memory;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShapeInternTest {
    @Test
    void equalListsShareOneTrimmedCopy() {
        assertTrue(LoadWindow.loading(), "the startup window is open in a fresh JVM");
        DoubleList a = DoubleArrayList.wrap(new double[]{0, 0.25, 0.75, 1});
        DoubleList b = DoubleArrayList.wrap(new double[]{0, 0.25, 0.75, 1, 99, 99}, 4); // merger output, longer array
        DoubleList ca = ShapeIntern.list(a);
        DoubleList cb = ShapeIntern.list(b);
        assertSame(ca, cb);
        assertEquals(a, cb);
        assertEquals(4, ((DoubleArrayList) cb).elements().length, "canonical copy is trimmed");
        // exact equality: -0.0 is not 0.0
        DoubleList neg = ShapeIntern.list(DoubleArrayList.wrap(new double[]{-0.0, 0.25, 0.75, 1}));
        assertNotSame(ca, neg);
        // other list types are left alone
        DoubleList view = it.unimi.dsi.fastutil.doubles.DoubleLists.unmodifiable(DoubleArrayList.wrap(new double[]{0, 1}));
        assertSame(view, ShapeIntern.list(view));
    }

    @Test
    void identifierNamespacesAreTheInternedLiteral() {
        String ns = new String("minecraft");
        assertNotSame("minecraft", ns);
        assertSame("minecraft", Ids.namespace(ns));
        String p1 = new String("stone"), p2 = new String("stone");
        assertSame(Ids.path(p1), Ids.path(p2));
    }
}
