package ee.vance.antimatter.frame;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class SectionOrderTest {
    private record Entry(int id) {}

    @Test
    void referencesAndOrderMatterEvenWhenElementsAreEqual() {
        SectionOrder order = new SectionOrder();
        Entry a = new Entry(1);
        Entry b = new Entry(1);
        Object[] cells = {a, b, null};
        long start = order.observe(cells, 2);
        cells[2] = new Entry(2);
        assertEquals(start, order.observe(cells.clone(), 2));
        cells[0] = b;
        cells[1] = a;
        long swapped = order.observe(cells, 2);
        assertNotEquals(start, swapped);
        cells[1] = new Entry(1);
        assertNotEquals(swapped, order.observe(cells, 2));
    }

    @Test
    void growthShrinkAndReloadNeverReuseStaleVersions() {
        SectionOrder order = new SectionOrder();
        Object[] cells = {new Object(), new Object(), new Object()};
        long one = order.observe(cells, 1);
        long three = order.observe(cells, 3);
        assertNotEquals(one, three);
        long again = order.observe(cells, 1);
        assertNotEquals(one, again);
        order.clear();
        assertNotEquals(again, order.observe(cells, 1));
        long empty = order.observe(cells, 0);
        order.clear();
        assertNotEquals(empty, order.observe(cells, 0));
    }
}
