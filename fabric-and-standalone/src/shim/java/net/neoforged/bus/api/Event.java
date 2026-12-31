package net.neoforged.bus.api;

/** Antimatter's own small event base for editions without a mod loader. Written from scratch; only what Antimatter uses. */
public abstract class Event {
    private boolean canceled;
    public boolean isCanceled() { return canceled; }
    void cancel(boolean c) { canceled = c; }
}
