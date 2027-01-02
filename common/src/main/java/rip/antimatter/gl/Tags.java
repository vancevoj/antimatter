package rip.antimatter.gl;

import rip.antimatter.core.Feature;

/** Compare padded label bounds after the nameplate matrix is in place. The first
 * overlap closes the run, as does any other draw. Only the run itself may reorder. */
public final class Tags {
    private static final float[] projected=new float[16], bounds=new float[4*64];
    private static int used;
    static boolean active;
    static boolean run;
    public static void begin(int width,int shift) {
        if (!Feature.TAG_BATCH.on() || !Feature.GL.on() || width<=0 || Batcher.depth==0) return;
        Mat.multiply(State.PROJECTION.m,State.PROJECTION.p,State.MODEL.m,State.MODEL.p,projected,0);
        float l=Float.POSITIVE_INFINITY, r=-l, t=l, b=r;
        for (int i=0;i<4;i++) {
            float x=(i<2?-1:1)*(width*.5f+6),y=shift+((i&1)==0?-5:14);
            float w=projected[3]*x+projected[7]*y+projected[15];
            if (!(w>0.001f)) return;
            float u=(projected[0]*x+projected[4]*y+projected[12])/w;
            float v=(projected[1]*x+projected[5]*y+projected[13])/w;
            l=Math.min(l,u);r=Math.max(r,u);t=Math.min(t,v);b=Math.max(b,v);
        }
        if (!(r>l && b>t)) return;
        if (used==bounds.length) run=false;
        for (int i=0;i<used && run;i+=4) {
            if (l<=bounds[i+2] && r>=bounds[i] && t<=bounds[i+3] && b>=bounds[i+1]) run=false;
        }
        if (!run) {
            Batcher.next(); used=0; run=true;
        }
        bounds[used++]=l;bounds[used++]=t;bounds[used++]=r;bounds[used++]=b;
        active=true;
        Batcher.decal+=2;
    }
    public static void end() {
        if (!active) return;
        active=false; Batcher.decal-=2;
    }
}
