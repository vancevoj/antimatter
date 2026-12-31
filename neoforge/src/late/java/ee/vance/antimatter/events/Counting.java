package ee.vance.antimatter.events;

import net.neoforged.bus.GeneratedEventListener;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventListener;

/**
 * Counts posts until the list is hot; calls exactly what the bus would, in its order. Template: installed as a hidden
 * class ({@link Hidden}), so it never shows in stack traces or crash reports of the listeners it calls.
 */
final class Counting extends GeneratedEventListener implements Head {
    private final EventListener[] listeners;
    private int count;
    private volatile boolean done;

    Counting(EventListener[] listeners) {
        this.listeners = listeners;
    }

    @Override
    public void invoke(Event event) {
        count++;
        for (EventListener l : listeners) {
            l.invoke(event);
        }
    }

    @Override
    public int takeCount() {
        int c = count;
        count = 0;
        return c;
    }

    @Override
    public boolean done() {
        return done;
    }

    @Override
    public void markDone() {
        done = true;
    }

    @Override
    public String toString() {
        return FastBus.listing("Antimatter counted dispatch", listeners);
    }
}
