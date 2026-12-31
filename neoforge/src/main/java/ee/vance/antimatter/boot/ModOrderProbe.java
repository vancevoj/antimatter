package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Log;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforgespi.language.IModInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Proof that Antimatter runs alone in FML's parallel loading steps ({@code boot.modOrder}): at the start and at the
 * end of its construction and of its client setup, every other mod loading worker is checked for a mod task in
 * progress (a stack inside FML's parallel dispatch). Also reports FML's sorted order and how many mods wait for
 * Antimatter. Lines in /antimatter boot.
 */
public final class ModOrderProbe {
    private static final List<String> LINES = new ArrayList<>();

    private ModOrderProbe() {
    }

    /** Other mods' parallel loading tasks running right now on other threads. */
    public static synchronized void check(String where) {
        try {
            int busy = 0;
            List<String> names = new ArrayList<>();
            Thread self = Thread.currentThread();
            for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                Thread t = e.getKey();
                if (t == self || !t.getName().startsWith("modloading-worker")) {
                    continue;
                }
                StackTraceElement[] st = e.getValue();
                for (int i = 0; i < st.length; i++) {
                    StackTraceElement f = st[i];
                    if (f.getClassName().equals("net.neoforged.fml.ModLoader") && f.getMethodName().startsWith("lambda$dispatchParallelTask")) {
                        busy++;
                        names.add(owner(st, i));
                        break;
                    }
                }
            }
            String line = String.format("Mod order check, %s at %.3f s: %s", where, BootClock.now(),
                    busy == 0 ? "no other mod's loading task running" : busy + " other loading tasks running, in " + names);
            LINES.add(line);
            Log.info(line);
        } catch (Throwable t) {
            LINES.add("Mod order check, " + where + ": failed " + t);
        }
    }

    /** The code that task is running: the deepest frame below FML's dispatch that is not FML, the event bus or the JDK. */
    private static String owner(StackTraceElement[] st, int dispatch) {
        String last = "?";
        for (int i = dispatch - 1; i >= 0; i--) {
            String c = st[i].getClassName();
            if (c.startsWith("net.neoforged.fml.") || c.startsWith("net.neoforged.bus.") || c.startsWith("java.") || c.startsWith("jdk.")
                    || c.startsWith("sun.") || c.contains("$$Lambda")) {
                continue;
            }
            last = c.substring(0, Math.min(c.length(), 60));
            break;
        }
        return last;
    }

    /** FML's sorted order and how many mods wait for Antimatter in every parallel step. */
    public static synchronized void order() {
        try {
            List<String> head = new ArrayList<>();
            List<ModContainer> sorted = new ArrayList<>();
            ModList.get().forEachModInOrder(sorted::add);
            for (int i = 0; i < Math.min(12, sorted.size()); i++) {
                head.add(sorted.get(i).getModId());
            }
            int waiting = 0;
            for (IModInfo mi : LoadingModList.get().getMods()) {
                for (IModInfo d : LoadingModList.get().getDependencies(mi)) {
                    if (d.getModId().equals("antimatter")) {
                        waiting++;
                        break;
                    }
                }
            }
            String line = String.format("FML order: %s ... (%d mods); %d of them wait for Antimatter in every parallel loading step", head, sorted.size(), waiting);
            LINES.add(line);
            Log.info(line);
        } catch (Throwable t) {
            LINES.add("FML order: unreadable " + t);
        }
    }

    public static synchronized List<String> report() {
        List<String> out = new ArrayList<>();
        out.add(ee.vance.antimatter.early.ModOrder.status());
        out.addAll(LINES);
        return out;
    }
}
