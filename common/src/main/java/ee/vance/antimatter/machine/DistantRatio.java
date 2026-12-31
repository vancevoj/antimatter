package ee.vance.antimatter.machine;

import java.lang.reflect.Method;

/** Optional DH public API. A named override lasts only while its exact value object is still ours. */
final class DistantRatio {
    private final Object value;
    private final Class<?> type;
    private final Method set;
    private final double initial;
    private Double mine;
    // An update listener can fail before or after replacing our existing token.
    private Double pending;

    private DistantRatio(Class<?> type, Object value, double initial) throws ReflectiveOperationException {
        this.type = type;
        this.value = value;
        this.initial = initial;
        set = type.getMethod("setValue", Object.class, String.class);
        type.getMethod("clearValue");
    }

    static DistantRatio open(Class<?> api, Object configs) throws ReflectiveOperationException {
        var multi = api.getMethod("multiThreading");
        var ratio = multi.getReturnType().getMethod("threadRuntimeRatio");
        var value = ratio.invoke(multi.invoke(configs));
        var type = ratio.getReturnType();
        var saved = type.getMethod("getTrueValue").invoke(value);
        if (!(saved instanceof Double base) || !(base > 0.25 && base <= 1)) return null;
        // An adapter copying values on read cannot provide an ownership token. Leave it alone.
        if (saved != type.getMethod("getTrueValue").invoke(value) || saved != type.getMethod("getValue").invoke(value)) return null;
        var control = new DistantRatio(type, value, base);
        return control.current() ? control : null;
    }

    private Object read(String name) throws ReflectiveOperationException {
        return type.getMethod(name).invoke(value);
    }

    boolean current() throws ReflectiveOperationException {
        return pending == null && Boolean.TRUE.equals(read("getCanBeOverrodeByApi"))
                && Double.valueOf(initial).equals(read("getTrueValue"))
                && Double.valueOf(requested()).equals(read("getValue"))
                && read("getApiValue") == mine;
    }

    double requested() {
        return mine == null ? initial : mine;
    }

    boolean reduce() throws ReflectiveOperationException {
        if (mine != null) return false;
        return request(Math.max(initial * 0.5, 0.25));
    }

    /** Hand back half the remaining duty gap. Never request the saved ceiling itself. */
    boolean relax() throws ReflectiveOperationException {
        if (mine == null) return false;
        return request((mine + initial) / 2);
    }

    private boolean request(double lower) throws ReflectiveOperationException {
        var min = read("getMinValue");
        var max = read("getMaxValue");
        if (min != null) {
            if (!(min instanceof Double floor)) return false;
            lower = Math.max(lower, floor);
        }
        if (!(lower < initial) || (max != null && (!(max instanceof Double ceiling) || !(lower <= ceiling)))) return false;
        if (!current()) return false;
        pending = lower;
        if (!Boolean.TRUE.equals(set.invoke(value, pending, "Antimatter")) || read("getApiValue") != pending) return false;
        mine = pending;
        pending = null;
        return current();
    }

    boolean release() throws ReflectiveOperationException {
        if (mine == null && pending == null) return true;
        Object actual = read("getApiValue");
        if (actual == null || (actual != mine && actual != pending)) {
            mine = pending = null;
            return false;
        }
        if (!Boolean.TRUE.equals(read("clearValue"))) return false;
        mine = pending = null;
        return read("getApiValue") == null;
    }
}
