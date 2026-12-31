package ee.vance.antimatter.boot.scanfix;

import java.util.function.Consumer;

/** Test fixture for CodeScanTest: only data work, a lambda, a helper in the same "mod". Never run. */
public final class Clean {
    static int counter;

    public static void onEvent(Object e) {
        counter++;
        Helper.add(e.hashCode());
        Consumer<Object> c = o -> Helper.add(o.hashCode());
        c.accept(e);
        if (e instanceof net.minecraft.client.resources.model.ModelManager) {
            counter--; // a type check reads no state
        }
    }
}
