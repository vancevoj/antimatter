package rip.antimatter.early;

import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;

import java.lang.ref.WeakReference;
import java.util.*;

/** One checked mixed-radix layout per immutable block state definition. */
public final class StateIndex {
    private static WeakReference<Map<?,?>> source=new WeakReference<>(null);
    private static StateIndex last;
    public final IBlockState[] states;
    final IProperty<?>[] properties;
    final Comparable<?>[][] values;
    final int[] stride;

    private StateIndex(Map<?,? extends IBlockState> map) {
        states=map.values().toArray(new IBlockState[0]);
        properties=states[0].getPropertyNames().toArray(new IProperty<?>[0]);
        values=new Comparable<?>[properties.length][];
        stride=new int[properties.length];
        int n=1;
        for(int i=properties.length-1;i>=0;i--) {
            values[i]=properties[i].getAllowedValues().toArray(new Comparable<?>[0]);
            stride[i]=n;
            n=Math.multiplyExact(n,values[i].length);
        }
        if (n!=states.length) throw new IllegalArgumentException();
        for(int i=0;i<n;i++) if (index(states[i])!=i) throw new IllegalArgumentException();
    }

    public static synchronized StateIndex create(Map<?,? extends IBlockState> map) {
        if (source.get()!=map) {
            source=new WeakReference<>(map);
            last=null;
            if (map.size()<2) return null;
            try { last=new StateIndex(map); }
            catch (RuntimeException incompatible) { return null; }
        }
        return last;
    }

    public int index(IBlockState state) {
        int result=0;
        for(int i=0;i<properties.length;i++) {
            Object actual=state.getProperties().get(properties[i]);
            int j=0;
            while (j<values[i].length && values[i][j]!=actual) j++;
            if (j==values[i].length) return -1;
            result+=stride[i]*j;
        }
        return result;
    }

    public IBlockState change(int index,IProperty<?> key,Comparable<?> value) {
        for(int i=0;i<properties.length;i++) {
            if (!properties[i].equals(key)) continue;
            int from=(index/stride[i])%values[i].length;
            for(int j=0;j<values[i].length;j++) {
                if (values[i][j]==value || (j!=from && values[i][j].equals(value)))
                    return states[index+(j-from)*stride[i]];
            }
            break;
        }
        throw new IllegalArgumentException("Invalid property "+key+" or value "+value+" for "+states[index].getBlock());
    }
}
