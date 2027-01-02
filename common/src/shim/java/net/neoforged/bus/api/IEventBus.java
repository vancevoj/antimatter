package net.neoforged.bus.api;

public interface IEventBus {
    <T extends Event> void addListener(EventPriority priority, Class<T> type, java.util.function.Consumer<T> listener);
    default <T extends Event> void addListener(Class<T> type, java.util.function.Consumer<T> listener) { addListener(EventPriority.NORMAL, type, listener); }
    <T extends Event> T post(T event);
    /** True when nothing listens to this event type or to a type above it: the caller may skip making the event. */
    boolean silent(Class<?> type);
}
