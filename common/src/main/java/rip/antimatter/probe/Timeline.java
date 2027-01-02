package rip.antimatter.probe;

import rip.antimatter.core.Feature;
import java.lang.management.*;
import java.util.*;
import java.util.concurrent.atomic.LongAdder;

/** Timing is local to this game. Each line is aggregated by stage, never by world or player name. */
public final class Timeline {
    static final Map<String,Long> boot = new LinkedHashMap<>();
    static final LongAdder[] work = {new LongAdder(),new LongAdder(),new LongAdder(),new LongAdder()};
    static final LongAdder[] count = {new LongAdder(),new LongAdder(),new LongAdder(),new LongAdder()};
    static final LongAdder remesh = new LongAdder();
    private static final long start = System.nanoTime();

    private Timeline() {}
    public static void mark(String stage) {
        if (Feature.BOOT_PROBE.on()) synchronized (boot) { boot.put(stage,System.nanoTime()-start); }
    }

    public static void listener(Object object,long begin) {
        long time = System.nanoTime()-begin;
        synchronized (boot) { boot.merge(object.getClass().getSimpleName(),time,Long::sum); }
    }

    public static void light(int type,long begin) {
        count[type].increment(); work[type].add(System.nanoTime()-begin);
    }

    public static void mesh() { if (Feature.LIGHT_PROBE.on()) remesh.increment(); }

    public static List<String> report(String input) {
        List<String> out = new ArrayList<>();
        switch (input.toLowerCase(Locale.ROOT).trim()) {
            case "/antimatter sim": return Ticks.report();
            case "/antimatter boot":
                if (!Feature.BOOT_PROBE.on()) out.add("Startup timing is off.");
                synchronized (boot) {
                    for (Map.Entry<String,Long> e:boot.entrySet())
                        out.add(e.getKey()+"  "+e.getValue()/1000000+" ms");
                }
                break;
            case "/antimatter light":
                if (!Feature.LIGHT_PROBE.on()) out.add("Light timing is off.");
                String[] names={"Local block","Local sky","Client block","Client sky"};
                for (int i=0;i<4;i++) out.add(names[i]+"  "+count[i].sum()+" checks, "+work[i].sum()/1000000+" ms");
                out.add("Section updates  "+remesh.sum());
                break;
            case "/antimatter memory":
                if (!Feature.MEM_PROBE.on()) { out.add("Memory timing is off."); break; }
                MemoryMXBean bean = ManagementFactory.getMemoryMXBean();
                MemoryUsage heap = bean.getHeapMemoryUsage();
                out.add("Heap  "+heap.getUsed()/1048576+" / "+heap.getMax()/1048576+" MiB");
                for (MemoryPoolMXBean pool:ManagementFactory.getMemoryPoolMXBeans()) {
                    MemoryUsage last=pool.getCollectionUsage();
                    if (last!=null) out.add(pool.getName()+" after GC  "+last.getUsed()/1048576+" MiB");
                    if ("Metaspace".equals(pool.getName())) out.add("Metaspace  "+pool.getUsage().getUsed()/1048576+" MiB");
                }
                long uptime = Math.max(1, ManagementFactory.getRuntimeMXBean().getUptime());
                for (GarbageCollectorMXBean gc:ManagementFactory.getGarbageCollectorMXBeans())
                    out.add(gc.getName()+"  "+gc.getCollectionCount()+" collections, "+gc.getCollectionTime()*60000/uptime+" ms/min");
                try {
                    Object threads = ManagementFactory.getThreadMXBean();
                    Class<?> type = Class.forName("com.sun.management.ThreadMXBean");
                    for (Thread t:Thread.getAllStackTraces().keySet()) if (t.getName().equals("Server thread")) {
                        long bytes = (Long)type.getMethod("getThreadAllocatedBytes",long.class).invoke(threads,t.getId());
                        if (bytes>=0) out.add("Local world allocation  "+bytes/1048576+" MiB");
                    }
                } catch (Exception ignored) {}
                try {
                    for (String line:java.nio.file.Files.readAllLines(java.nio.file.Paths.get("/proc/self/status")))
                        if (line.startsWith("VmRSS:")) out.add("Resident memory  "+line.substring(6).trim());
                } catch (Exception ignored) {}
                break;
            default: return null;
        }
        return out;
    }
}
