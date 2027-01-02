package rip.antimatter.early;

import rip.antimatter.core.Feature;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Standalone already has all patches baked. Forge owns class definition, so on Forge
 * fill its own raw byte cache only. Neither path runs class initializers. */
public final class ClassWarmup {
    public interface Bytes { byte[] read(String name) throws IOException; }
    private static Bytes forge;
    private static final AtomicInteger loaded=new AtomicInteger();
    private static final AtomicInteger skipped=new AtomicInteger();
    private static volatile boolean urgent;
    public static void needed() { urgent=true; }
    private static boolean started, joined;
    static void yieldToMenu() {
        while (!urgent && Feature.BOOT_NEED_TIME.on() && Instant.usingMenu()) {
            try { Thread.sleep(20); }
            catch (InterruptedException stop) { Thread.currentThread().interrupt(); return; }
        }
    }

    public static synchronized void start(Bytes source) {
        if (started) return;
        started=true;
        forge=source;
        if (Feature.BOOT_PREFETCH.on() && Feature.BOOT_PARALLEL.on()) launch(0);
    }

    public static synchronized void join() {
        if (!joined && Feature.JOIN_PREFETCH.on()) {
            joined=true;
            launch(1);
        }
    }

    static void worker(Runnable job,String name) {
        Thread t=new Thread(job,"Antimatter "+name);
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private static void launch(int stage) {
        worker(()->{
            ClassLoader loader=ClassWarmup.class.getClassLoader();
            List<String> list=new ArrayList<>();
            try (InputStream stream=loader.getResourceAsStream("antimatter-prefetch.txt")) {
                if (stream==null) return;
                BufferedReader reader=new BufferedReader(new InputStreamReader(stream,"UTF-8"));
                for (String row;(row=reader.readLine())!=null;) {
                    if (row.length()>1 && row.charAt(0)=='0'+stage) list.add(row.substring(1));
                }
            } catch (IOException ignored) { return; }
            AtomicInteger next=new AtomicInteger();
            Runnable work=()->{
                for (int i;(i=next.getAndIncrement())<list.size();) {
                    if ((i&7)==0) yieldToMenu();
                    String name=list.get(i);
                    try {
                        if (forge==null) Class.forName(name,false,loader);
                        else if (forge.read(name)==null) { skipped.incrementAndGet(); continue; }
                        loaded.incrementAndGet();
                    } catch (IOException | RuntimeException | ClassNotFoundException | LinkageError ex) {
                        skipped.incrementAndGet();
                    }
                }
            };
            if (stage==0) for (int i=1;i<Math.min(3,Runtime.getRuntime().availableProcessors()-1);i++)
                worker(work,"prefetch "+i);
            work.run();
        },stage==0?"prefetch":"join classes");
    }
}
