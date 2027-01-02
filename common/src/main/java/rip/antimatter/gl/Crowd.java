package rip.antimatter.gl;

import rip.antimatter.core.Feature;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.*;

/** Workers receive immutable model corners, a matrix snapshot and a private range
 * of position slots. Colours, light and draw order stay on the client thread. */
final class Crowd implements Runnable {
    private static final int GROUP=16;
    private static final ArrayList<Crowd> groups=new ArrayList<>();
    private static int count;
    private static long parallel;
    private static final class Pool {
        static final ExecutorService workers=Executors.newFixedThreadPool(
                Math.min(3,Math.max(1,Runtime.getRuntime().availableProcessors()-2)),job->{
                    Thread t=new Thread(job,"Antimatter model placement");
                    t.setDaemon(true);
                    t.setPriority(Thread.NORM_PRIORITY-1);
                    return t;
                });
    }
    private final Shape[] models=new Shape[GROUP];
    private final int[][] to=new int[GROUP][];
    private final float[] pose=new float[GROUP*16];
    private final int[] first=new int[GROUP];
    private float[] scratch=new float[256];
    private Future<?> pending;
    private int size;

    static boolean add(Batcher.Batch batch,Shape shape,float[] matrix,int p) {
        if (!Feature.CROWD.on() || Batcher.depth==0 || count>=1024*GROUP || Runtime.getRuntime().availableProcessors()<2)
            return false;
        int group=count/GROUP;
        if (group==groups.size()) groups.add(new Crowd());
        Crowd c=groups.get(group);
        int i=c.size++;
        c.models[i]=shape;
        c.to[i]=batch.v;
        c.first[i]=batch.n;
        System.arraycopy(matrix,p,c.pose,i*16,16);
        count++;
        if (c.size==GROUP) {
            c.pending=Pool.workers.submit(c);
            parallel+=GROUP;
        }
        return true;
    }

    static void finish() {
        if (count==0) return;
        boolean interrupted=false;
        for (int j=(count-1)/GROUP;j>=0;j--) {
            Crowd c=groups.get(j);
            if (c.pending==null) c.run();
            else for (;;) {
                try { c.pending.get(); break; }
                catch (InterruptedException ignore) { interrupted=true; }
                catch (ExecutionException failed) { c.run(); break; }
            }
            c.pending=null;
            Arrays.fill(c.models,0,c.size,null);
            Arrays.fill(c.to,0,c.size,null);
            c.size=0;
        }
        count=0;
        if (interrupted) Thread.currentThread().interrupt();
    }

    @Override public void run() {
        for (int index=0;index<size;index++) {
            Shape s=models[index];
            int[] v=to[index];
            int pos=first[index],p=index*16;
            float[] x=s.corners;
            if (scratch.length<x.length) scratch=new float[x.length*2];
            for (int i=0;i<x.length;i+=3) {
                for (int d=0;d<3;d++) {
                    int j=p+d;
                    scratch[i+d]=pose[j]*x[i]+pose[j+4]*x[i+1]+pose[j+8]*x[i+2]+pose[j+12];
                }
            }
            for (int offset:s.corner) {
                v[pos]=Float.floatToRawIntBits(scratch[offset]);
                v[pos+1]=Float.floatToRawIntBits(scratch[offset+1]);
                v[pos+2]=Float.floatToRawIntBits(scratch[offset+2]);
                pos+=Batcher.V;
            }
        }
    }
}
