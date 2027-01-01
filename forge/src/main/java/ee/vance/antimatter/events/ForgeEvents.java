package ee.vance.antimatter.events;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraftforge.eventbus.ASMEventHandler;
import net.minecraftforge.eventbus.EventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.IEventExceptionHandler;
import net.minecraftforge.eventbus.api.IEventListener;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** Only client render posts on Forge's own default bus. Forge still owns registration and array invalidation. */
public final class ForgeEvents {
    private static final ClassValue<Slot> SLOTS = new ClassValue<>() {
        @Override protected Slot computeValue(Class<?> type) { return new Slot(); }
    };
    private static volatile Live live;
    private static final class Slot {
        volatile Batch batch;
    }

    private ForgeEvents() {}

    static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static final class Live {
        final EventBus bus;
        final Field shutdown;
        final IEventExceptionHandler errors;
        final int id;
        final boolean phases;
        final Field filter, handler, subscription;

        Live(EventBus bus) throws ReflectiveOperationException {
            this.bus = bus;
            filter = field(ASMEventHandler.class, "filter");
            handler = field(ASMEventHandler.class, "handler");
            subscription = field(ASMEventHandler.class, "subInfo");
            shutdown = field(EventBus.class, "shutdown");
            id = field(EventBus.class, "busID").getInt(bus);
            errors = (IEventExceptionHandler) field(EventBus.class, "exceptionHandler").get(bus);
            phases = field(EventBus.class, "trackPhases").getBoolean(bus);
            if (field(EventBus.class, "baseType").get(bus) != Event.class) throw new IllegalStateException("custom event type");
        }
    }

    static final class Batch {
        final Live bus;
        final IEventListener[] listeners;
        final IEventListener compiled;
        final Route route;

        Batch(Live bus, Class<?> type, IEventListener[] listeners) throws ReflectiveOperationException {
            this.bus = bus;
            this.listeners = listeners;
            List<Compiler.Step> steps = new ArrayList<>();
            for (int i = 0; i < listeners.length; i++) {
                IEventListener listener = listeners[i];
                if (!bus.phases && listener.getClass() == EventPriority.class) continue;
                boolean check = false;
                // Forge checks cancellation, then an optional generic filter, then calls the generated handler.
                // Keep generic and custom wrappers intact. The annotation on a plain handler never changes.
                if (listener.getClass() == ASMEventHandler.class && bus.filter.get(listener) == null) {
                    check = !((SubscribeEvent) bus.subscription.get(listener)).receiveCanceled();
                    listener = (IEventListener) bus.handler.get(listener);
                }
                steps.add(new Compiler.Step(Compiler.Kind.LISTENER, listener, null, check, i));
            }
            compiled = Compiler.compile(steps, type.getName(), this);
            route = Feature.EVENTS_ROUTE.on() ? Route.find(bus.bus, type, steps, this) : null;
        }

        void failure(Event event, int index, Throwable t) {
            bus.errors.handleException(bus.bus, event, listeners, index, t);
        }
    }

    public static boolean post(IEventBus bus, Event event, Operation<Boolean> original) {
        if (!Feature.EVENTS_COMPILED.on() || bus.getClass() != EventBus.class) return original.call(bus, event);
        IEventListener call = null;
        try {
            Live state = live;
            if (state == null) {
                live = state = new Live((EventBus) bus);
                Log.info("Compiled render listeners active on Forge");
            }
            if (state.bus == bus && !state.shutdown.getBoolean(bus)) {
                Class<?> type = event.getClass();
                IEventListener[] list = event.getListenerList().getListeners(state.id);
                Slot slot = SLOTS.get(type);
                Batch batch = slot.batch;
                if (batch == null || batch.listeners != list || batch.bus != state) {
                    slot.batch = batch = new Batch(state, type, list);
                }
                call = batch.route == null || !Feature.EVENTS_ROUTE.on() ? batch.compiled : batch.route.choose(event);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            Guard.fail(Feature.EVENTS_COMPILED, unsupported);
        }
        // Listener failures must propagate. No retry after a listener has run.
        if (call == null) return original.call(bus, event);
        call.invoke(event);
        return event.isCanceled();
    }
}
