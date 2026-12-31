package net.neoforged.bus.api;

public interface ICancellableEvent {
    default void setCanceled(boolean canceled) { ((Event) this).cancel(canceled); }
    default boolean isCanceled() { return ((Event) this).isCanceled(); }
}
