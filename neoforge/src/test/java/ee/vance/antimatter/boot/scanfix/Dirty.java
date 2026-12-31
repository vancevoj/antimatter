package ee.vance.antimatter.boot.scanfix;

import java.util.function.Supplier;

/** Test fixture: reaches the model manager two calls deep, through a method reference. */
public final class Dirty {
    public static void onEvent(Object e) {
        Supplier<Object> s = Helper::models;
        s.get();
    }

    public static void viaAbstract(Api api) {
        api.run();
    }

    public interface Api {
        void run();
    }
}
