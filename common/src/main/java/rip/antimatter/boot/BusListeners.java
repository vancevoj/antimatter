package rip.antimatter.boot;

import rip.antimatter.events.FastBus;

/** Without a mod loader every listener is Antimatter's own and known. */
public final class BusListeners {
    private BusListeners() {
    }

    public static FastBus.Registrations standardWorldStages() { return FastBus.registrations(null); }
}
