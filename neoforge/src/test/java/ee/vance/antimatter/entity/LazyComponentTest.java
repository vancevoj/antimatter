package ee.vance.antimatter.entity;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LazyComponentTest {
    @Test
    void resolvesOnlyOnFirstReadAndUsesTheOriginalReceiverForEachEvent() {
        Object receiver = new Object();
        Component[] names = {Component.literal("before"), Component.literal("after")};
        int[] calls = {0};
        Operation<Component> original = args -> {
            assertEquals(1, args.length);
            assertSame(receiver, args[0]);
            return names[calls[0]++];
        };

        LazyComponent first = new LazyComponent(receiver, original);
        assertFalse(first.built());
        assertEquals(0, calls[0]);
        assertEquals("before", first.getString());
        assertTrue(first.built());
        assertSame(names[0], first.real());
        assertSame(names[0].getStyle(), first.getStyle());
        assertEquals(1, calls[0]);

        LazyComponent second = new LazyComponent(receiver, original);
        assertSame(names[1], second.real());
        assertSame(names[0], first.real());
        assertEquals(2, calls[0]);
    }

    @Test
    void failedReadsKeepTheWrappedOperationForRetry() {
        Object receiver = new Object();
        int[] calls = {0};
        LazyComponent name = new LazyComponent(receiver, args -> {
            assertSame(receiver, args[0]);
            if (++calls[0] == 1) throw new IllegalStateException();
            return Component.literal("ready");
        });
        assertThrows(IllegalStateException.class, name::real);
        assertFalse(name.built());
        assertEquals("ready", name.getString());
        assertEquals(2, calls[0]);
    }

    @Test
    void supplierConstructorStillDefersAndMemoizes() {
        int[] calls = {0};
        LazyComponent name = new LazyComponent(() -> Component.literal("event " + ++calls[0]));
        assertEquals(0, calls[0]);
        assertEquals("event 1", name.getString());
        assertEquals("event 1", name.getString());
    }
}
