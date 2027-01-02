package rip.antimatter.early;

import java.util.WeakHashMap;
import java.lang.ref.WeakReference;

/** Equal paths share one string. The table owns neither keys nor values. */
public final class SharedNames {
    private static final WeakHashMap<String,WeakReference<String>> paths = new WeakHashMap<>();
    private SharedNames() {}
    public static synchronized String keep(String value) {
        WeakReference<String> ref=paths.get(value);
        String result=ref==null ? null : ref.get();
        if (result!=null) return result;
        paths.put(value,new WeakReference<>(value));
        return value;
    }
}
