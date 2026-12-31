package ee.vance.antimatter.neo;

import net.neoforged.bus.EventBus;
import net.neoforged.bus.ListenerList;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Whether anybody listens to an event of NeoForge's game bus. Asked every time, so a listener added later counts from then on. */
public final class Heard {
    private static final MethodHandle LIST = list();
    private final Class<? extends Event> type;
    private ListenerList listeners;

    public Heard(Class<? extends Event> type) {
        this.type = type;
    }

    private static MethodHandle list() {
        try {
            return MethodHandles.privateLookupIn(EventBus.class, MethodHandles.lookup()).findVirtual(EventBus.class, "getListenerList", MethodType.methodType(ListenerList.class, Class.class));
        } catch (ReflectiveOperationException | RuntimeException otherBus) {
            return null;
        }
    }

    /** True when it cannot be told. */
    public boolean now() {
        ListenerList l = listeners;
        if (l == null) {
            if (LIST == null || !(NeoForge.EVENT_BUS instanceof EventBus bus)) return true;
            try {
                listeners = l = (ListenerList) LIST.invokeExact(bus, (Class<?>) type);
            } catch (Throwable t) {
                return true;
            }
        }
        return l.getListeners().length != 0;
    }
}
