package ee.vance.antimatter.events;

/** What the poller asks of the dispatcher it installed (hidden classes are only reachable through an interface). */
interface Head {
    /** Posts since the last call (counting stage only). */
    default int takeCount() {
        return 0;
    }

    /** No dispatcher can be built for this list; it keeps counting and is never retried. */
    default boolean done() {
        return true;
    }

    default void markDone() {
    }

    /** Compiles the keys seen since the last pass (routed stage only). */
    default void compilePending() throws ReflectiveOperationException {
    }
}
