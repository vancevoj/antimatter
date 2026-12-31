package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Evidence for "can NeoForge's setup events (common setup, client setup, registration events, IMC, load complete) run
 * after the title screen without a mod noticing?". In vanilla NeoForge they all run before the game bus starts, and the
 * title screen comes after. Running them later means either the game bus starts first (every mod listener that fires on
 * the menus could run before its mod's setup), or the title screen runs without the game bus (no mod sees it). So they
 * can move only when no mod has both setup work and code that runs on the menus, and setup registers no game bus
 * listeners. This counts both on the running pack, once everything is loaded, for {@code /antimatter boot}.
 */
public final class SetupInventory {
    // Built on first use: the boot clock reaches this class long before the event classes are wanted.
    private static Class<?>[] setup() {
        return new Class<?>[]{
            net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent.class,
            net.neoforged.fml.event.lifecycle.FMLClientSetupEvent.class,
            net.neoforged.fml.event.lifecycle.InterModEnqueueEvent.class,
            net.neoforged.fml.event.lifecycle.InterModProcessEvent.class,
            net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent.class};
    }

    private static Class<?>[] menu() {
        return new Class<?>[]{
            net.neoforged.neoforge.client.event.ScreenEvent.Init.Post.class,
            net.neoforged.neoforge.client.event.ScreenEvent.Init.Pre.class,
            net.neoforged.neoforge.client.event.ScreenEvent.Render.Post.class,
            net.neoforged.neoforge.client.event.ScreenEvent.Render.Pre.class,
            net.neoforged.neoforge.client.event.ScreenEvent.Opening.class,
            net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre.class,
            net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Pre.class,
            net.neoforged.neoforge.client.event.ClientTickEvent.Pre.class,
            net.neoforged.neoforge.client.event.ClientTickEvent.Post.class,
            net.neoforged.neoforge.client.event.RenderFrameEvent.Pre.class,
            net.neoforged.neoforge.client.event.RenderFrameEvent.Post.class,
            net.neoforged.neoforge.client.event.InputEvent.Key.class,
            net.neoforged.neoforge.client.event.InputEvent.MouseButton.Pre.class};
    }

    private static Set<Object> keysAtSetup;
    private static final Set<String> REGISTERED_IN_SETUP = new TreeSet<>();
    private static List<String> lines = List.of();

    private SetupInventory() {
    }

    /** Boot marks: the game bus registrations made while the setup events run are the difference of two snapshots. */
    static void mark(String name) {
        if (!Feature.BOOT_PROBE.on()) {
            return;
        }
        try {
            if (name.equals("mods.common_setup")) {
                keysAtSetup = keys();
            } else if (name.equals("mods.complete.end") && keysAtSetup != null) {
                Set<Object> now = keys();
                for (Object k : now) {
                    if (!keysAtSetup.contains(k)) {
                        Class<?> c = k instanceof Class<?> cl ? cl : k.getClass();
                        REGISTERED_IN_SETUP.add(ModOwner.of(c));
                    }
                }
                keysAtSetup = null;
            }
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private static Set<Object> keys() throws Exception {
        Object bus = NeoForge.EVENT_BUS;
        Field f = bus.getClass().getDeclaredField("listeners");
        f.setAccessible(true);
        Map<Object, ?> m = (Map<Object, ?>) f.get(bus);
        Set<Object> out = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        out.addAll(m.keySet());
        return out;
    }

    /** Everything is loaded: count, log once, keep for /antimatter boot. */
    static void loaded() {
        if (!Feature.BOOT_PROBE.on()) {
            return;
        }
        try {
            Map<String, Integer> setupByMod = new TreeMap<>();
            for (ModContainer mc : ModList.get().getSortedMods()) {
                IEventBus bus = mc.getEventBus();
                if (bus == null) {
                    continue;
                }
                int n = 0;
                for (Class<?> e : setup()) {
                    List<Object> ls = BusListeners.of(bus, e);
                    if (ls != null) {
                        for (Object l : ls) {
                            BusListeners.Target t = BusListeners.target(l);
                            String owner = t == null ? "?" : ModOwner.ofInternal(t.internalName());
                            // A mod bus also carries listeners of other mods' classes; count the mod that owns the code.
                            if (owner != null && !owner.equals("minecraft")) {
                                n++;
                            }
                        }
                    }
                }
                if (n > 0) {
                    setupByMod.merge(mc.getModId(), n, Integer::sum);
                }
            }
            Map<String, Integer> menuByMod = new TreeMap<>();
            for (Class<?> e : menu()) {
                List<Object> ls = BusListeners.of(e);
                if (ls == null) {
                    continue;
                }
                for (Object l : ls) {
                    BusListeners.Target t = BusListeners.target(l);
                    String owner = t == null ? "?" : ModOwner.ofInternal(t.internalName());
                    if (owner != null && !owner.equals("antimatter")) {
                        menuByMod.merge(owner, 1, Integer::sum);
                    }
                }
            }
            // Lazy model baking (each model baked on first use) cannot hand these listeners every model at once.
            Set<String> wholeMap = new TreeSet<>();
            for (ModContainer mc : ModList.get().getSortedMods()) {
                IEventBus bus = mc.getEventBus();
                if (bus == null) {
                    continue;
                }
                for (Class<?> e : new Class<?>[]{net.neoforged.neoforge.client.event.ModelEvent.ModifyBakingResult.class,
                        net.neoforged.neoforge.client.event.ModelEvent.BakingCompleted.class}) {
                    List<Object> ls = BusListeners.of(bus, e);
                    if (ls != null) {
                        for (Object l : ls) {
                            BusListeners.Target t = BusListeners.target(l);
                            String owner = t == null ? "?" : ModOwner.ofInternal(t.internalName());
                            if (owner != null && !owner.equals("antimatter")) {
                                wholeMap.add(owner);
                            }
                        }
                    }
                }
            }
            Set<String> both = new TreeSet<>(setupByMod.keySet());
            both.retainAll(menuByMod.keySet());
            List<String> out = new ArrayList<>();
            out.add(String.format("Setup events after the title: %s. %d mods have setup listeners, %d have listeners that run on the menus, %d have both%s; %d register game bus listeners during setup%s",
                    both.isEmpty() && REGISTERED_IN_SETUP.isEmpty() ? "possible" : "not without a mod noticing (kept before the title)",
                    setupByMod.size(), menuByMod.size(), both.size(), both.isEmpty() ? "" : " (" + first(both, 12) + ")",
                    REGISTERED_IN_SETUP.size(), REGISTERED_IN_SETUP.isEmpty() ? "" : " (" + first(REGISTERED_IN_SETUP, 12) + ")"));
            double bake = BootClock.boot("models.bake.end") - BootClock.boot("models.bake");
            double resolve = BootClock.boot("models.resolve.end") - BootClock.boot("models.resolve");
            out.add(String.format("Lazy model baking: %s. Model chain: blockstates and parents %.2f s, baking %.2f s (serial); %d mods take every baked model at once (ModifyBakingResult or BakingCompleted)%s",
                    wholeMap.isEmpty() ? "possible" : "not exact here", resolve, bake, wholeMap.size(), wholeMap.isEmpty() ? "" : " (" + first(wholeMap, 12) + ")"));
            lines = out;
            for (String l : out) {
                Log.info(l);
            }
        } catch (Throwable t) {
            lines = List.of("Setup events after the title: inventory failed: " + t);
        }
    }

    private static String first(Set<String> s, int n) {
        List<String> l = new ArrayList<>(s);
        return String.join(", ", l.subList(0, Math.min(n, l.size()))) + (l.size() > n ? ", ..." : "");
    }

    public static List<String> report() {
        return lines;
    }
}
