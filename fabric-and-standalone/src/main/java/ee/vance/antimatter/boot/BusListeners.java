package ee.vance.antimatter.boot;

import ee.vance.antimatter.events.FastBus;

import java.util.List;

/** Without a mod loader every listener is Antimatter's own and known. */
public final class BusListeners {
    public record Target(String internalName, String method) {
        String describe() { return internalName.replace('/', '.') + (method == null ? "" : "." + method); }
    }

    private BusListeners() {
    }

    public static FastBus.Registrations standardWorldStages() { return FastBus.registrations(null); }
    static List<Object> of(Class<?> event) { return List.of(); }
    static Target target(Object listener) { return null; }
    static Target ofObject(Object o, String method) { return new Target(o.getClass().getName().replace('.', '/'), method); }
}
