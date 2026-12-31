package ee.vance.antimatter.plain;

import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/** One array per event class, looked up through ClassValue: a post without listeners costs one field read. */
public final class Bus implements IEventBus {
    private record Entry(int priority, int order, Class<?> type, Consumer<Event> listener) { }
    private static final class Slot { volatile Consumer<Event>[] list; }
    private final List<Entry> entries = new ArrayList<>();
    private final List<Slot> slots = new ArrayList<>();
    private final ClassValue<Slot> byClass = new ClassValue<>() {
        @Override protected Slot computeValue(Class<?> type) {
            synchronized (entries) { Slot s = new Slot(); s.list = build(type); slots.add(s); types.add(type); return s; }
        }
    };
    private final List<Class<?>> types = new ArrayList<>();

    @SuppressWarnings("unchecked")
    private Consumer<Event>[] build(Class<?> type) {
        return entries.stream().filter(e -> e.type.isAssignableFrom(type)).map(Entry::listener).toArray(Consumer[]::new);
    }

    @Override @SuppressWarnings("unchecked")
    public <T extends Event> void addListener(EventPriority priority, Class<T> type, Consumer<T> listener) {
        synchronized (entries) {
            entries.add(new Entry(priority.ordinal(), entries.size(), type, (Consumer<Event>) listener));
            entries.sort(Comparator.comparingInt(Entry::priority).thenComparingInt(Entry::order));
            for (int i = 0; i < slots.size(); i++) slots.get(i).list = build(types.get(i));
        }
    }

    @Override public <T extends Event> T post(T event) {
        for (Consumer<Event> c : byClass.get(event.getClass()).list) if (!event.isCanceled()) c.accept(event);
        return event;
    }

    @Override public boolean silent(Class<?> type) {
        if (byClass.get(type).list.length > 0) return false;
        synchronized (entries) { for (Entry e : entries) if (type.isAssignableFrom(e.type)) return false; }
        return true;
    }
}
