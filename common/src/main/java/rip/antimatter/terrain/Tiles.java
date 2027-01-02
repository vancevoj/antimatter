package rip.antimatter.terrain;

/** Merge consecutive halves of one flat, uniformly lit face. A texture seam is never removed. */
public final class Tiles {
    private Tiles() {}

    public static int merge(int[] v,int n) {
        int write=0;
        for (int i=0;i<n;i+=28) {
            if (write>=28 && join(v,write-28,i)) continue;
            if (i!=write) System.arraycopy(v,i,v,write,28);
            write+=28;
        }
        return write;
    }

    private static boolean join(int[] v,int a,int b) {
        if (v[a+3]!=v[b+3] || v[a+6]!=v[b+6]) return false;
        for (int edge=0; edge<4; edge++) {
            int p=a+7*edge,q=a+7*((edge+1)&3),r=a+7*((edge+2)&3),s=a+7*((edge+3)&3);
            int t=b+7*edge,u=b+7*((edge+1)&3);
            if (!equal(v,p,b+7*((edge+3)&3)) || !equal(v,q,b+7*((edge+2)&3))) continue;
            if (!even(v,s,p,t) || !even(v,r,q,u)) continue;
            if (v[s+3]!=v[r+3] || v[s+6]!=v[r+6]) continue;
            int axes=0;
            for (int k=0;k<=5;k++) {
                if (k==3) continue;
                if ((double)f(v[s+k])+f(v[u+k])!=(double)f(v[r+k])+f(v[t+k])) return false;
                if (k<3 && (v[s+k]!=v[r+k] || v[s+k]!=v[t+k])) axes++;
            }
            if (axes!=2) return false;
            System.arraycopy(v,t,v,p,7);
            System.arraycopy(v,u,v,q,7);
            return true;
        }
        return false;
    }

    private static boolean equal(int[] v,int a,int b) {
        for (int k=0;k<7;k++) if (v[a+k]!=v[b+k]) return false;
        return true;
    }

    private static boolean even(int[] v,int a,int b,int c) {
        for (int k=0;k<7;k++) {
            if (k==3 || k==6) {
                if (v[a+k]!=v[b+k] || v[b+k]!=v[c+k]) return false;
            } else if ((double)f(v[a+k])+f(v[c+k])!=2.0*f(v[b+k])) return false;
        }
        return true;
    }
    private static float f(int bits) { return Float.intBitsToFloat(bits); }
}
