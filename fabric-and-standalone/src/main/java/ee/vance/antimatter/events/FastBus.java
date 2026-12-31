package ee.vance.antimatter.events;

import net.neoforged.neoforge.common.NeoForge;

import java.util.List;

/** Without a mod loader only Antimatter listens to events, so there is nothing to compile or route. */
public final class FastBus {
    public static final class Registrations {
        private static final Registrations ONE = new Registrations();
        public boolean unchanged() { return true; }
    }

    private FastBus() {
    }

    public static void init() {
    }

    public static List<String> lines() {
        return List.of("Events: only Antimatter listens (no mod loader)");
    }

    public static Registrations registrations(Class<?> type) {
        return Registrations.ONE;
    }

    public static boolean silent(Class<?> type) {
        return NeoForge.EVENT_BUS.silent(type);
    }
}
