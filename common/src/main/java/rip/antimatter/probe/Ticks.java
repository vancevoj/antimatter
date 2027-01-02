package rip.antimatter.probe;

import java.lang.management.*;
import java.util.*;
import rip.antimatter.core.Feature;

/** Rolling statistics of the integrated world's own ticks. */
public final class Ticks {
    private static final long[] window=new long[256];
    private static long begin,allocated,collections;
    private static int sample;
    private Ticks() {}
    public static void start() {
        if (!Feature.SIM_STATS.on()) return;
        if ((sample&63)==0) {
            long bytes=0;
            try {
                Class<?> klass=Class.forName("com.sun.management.ThreadMXBean");
                bytes=(Long)klass.getMethod("getThreadAllocatedBytes",long.class)
                        .invoke(ManagementFactory.getThreadMXBean(),Thread.currentThread().getId());
            } catch(Exception ignored) {}
            allocated=bytes;
            long time=0;
            for (GarbageCollectorMXBean gc:ManagementFactory.getGarbageCollectorMXBeans()) time+=gc.getCollectionTime();
            collections=time;
        }
        begin=System.nanoTime();
    }
    public static synchronized void end() {
        if (Feature.SIM_STATS.on() && begin!=0) window[sample++&255]=System.nanoTime()-begin;
        begin=0;
    }
    public static synchronized void reset() { sample=0;begin=allocated=collections=0; }
    public static synchronized List<String> report() {
        if (sample==0) return Collections.singletonList("No local tick samples.");
        long[] data=Arrays.copyOf(window,Math.min(sample,window.length));
        Arrays.sort(data);
        long sum=0;
        for(long n:data) sum+=n;
        return Arrays.asList(String.format(Locale.ROOT,"Local ticks  mean %.2f ms, p99 %.2f ms (%d ticks)",
                sum/1e6/data.length,data[(data.length*99-1)/100]/1e6,data.length),
                "Local allocation  "+allocated/1048576+" MiB, total GC pauses "+collections+" ms");
    }
}
