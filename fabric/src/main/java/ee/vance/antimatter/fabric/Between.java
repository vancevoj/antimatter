package ee.vance.antimatter.fabric;

import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.start.Start;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Fabric starts its mods in one call, one after the other on the game's thread. With many of them the window stood still for as long, and a click
 * or F11 waited. Between two mods the picture of the start goes on now: this class stands there as one more start point of ours. The mods keep
 * their order, their thread and everything else.
 */
public final class Between implements ModInitializer, ClientModInitializer {
    @Override
    public void onInitialize() {
        Start.pump();
    }

    @Override
    public void onInitializeClient() {
        Start.pump();
    }

    /** Before any mod started. Fabric has no way to ask for this, so it is done in its own list; where that looks different, nothing happens. */
    @SuppressWarnings("unchecked")
    static void mods() {
        try {
            Object storage = read(FabricLoader.getInstance(), "entrypointStorage");
            Map<String, List<Object>> all = (Map<String, List<Object>>) read(storage, "entryMap");
            Object ours = null;
            for (Object e : all.getOrDefault("preLaunch", List.of())) if (String.valueOf(read(e, "value")).equals(PreLaunch.class.getName())) ours = e;
            if (ours == null) return;
            Constructor<?> make = null;
            for (Constructor<?> c : ours.getClass().getDeclaredConstructors()) if (c.getParameterCount() == 3 && c.getParameterTypes()[2] == String.class) make = c;
            if (make == null) return;
            make.setAccessible(true);
            Object breath = make.newInstance(read(ours, "mod"), read(ours, "adapter"), Between.class.getName());
            for (String when : new String[]{"main", "client"}) {
                List<Object> mods = all.get(when);
                if (mods == null || mods.size() < 2) continue;
                List<Object> with = new ArrayList<>(mods.size() * 2);
                for (Object m : mods) {
                    if (!with.isEmpty()) with.add(breath);
                    with.add(m);
                }
                all.put(when, with);
            }
        } catch (ReflectiveOperationException | RuntimeException other) {
            Log.info("Start: no pictures between the mods with this Fabric Loader: " + other);
        }
    }

    private static Object read(Object from, String name) throws ReflectiveOperationException {
        Field f = from.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(from);
    }
}
