package ee.vance.antimatter.land;

import ee.vance.antimatter.platform.Mods;

import java.lang.reflect.Method;
import java.util.Set;

/**
 * Other mods that do the same job. Asked while the game runs, not once: a player may have Distant Horizons installed and its picture
 * switched off, or Iris without a pack, and then there is nothing in the way.
 */
final class LandOthers {
    private static final long EVERY = 500_000_000L;
    private static final boolean HORIZONS = has("distanthorizons"), VOXY = has("voxy"), IRIS = has("iris") || has("oculus");
    private static volatile boolean land, pack;
    private static volatile long looked;
    private static Object iris;
    private static Method inUse;

    private LandOthers() {
    }

    private static boolean has(String mod) {
        try {
            Set<String> ids = Mods.ids();
            return ids != null && ids.contains(mod);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Somebody else draws a horizon right now: two at the same place make no picture. */
    static boolean land() {
        look();
        return VOXY || land;
    }

    /** A shader pack of another mod draws the world. It knows nothing of our land. */
    static boolean pack() {
        look();
        return pack;
    }

    private static void look() {
        if (!HORIZONS && !IRIS) return;
        long now = System.nanoTime();
        if (looked != 0 && now - looked < EVERY) return;
        looked = now;
        if (HORIZONS) land = horizons();
        if (IRIS) pack = iris();
    }

    /** Through its public interface, by name: whichever version is there. When it cannot be asked it counts as drawing. */
    private static boolean horizons() {
        try {
            Object configs = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed").getField("configs").get(null);
            if (configs == null) return true;
            Object graphics = call(configs, "com.seibel.distanthorizons.api.interfaces.config.IDhApiConfig", "graphics");
            String type = "com.seibel.distanthorizons.api.interfaces.config.client.IDhApiGraphicsConfig", value = "com.seibel.distanthorizons.api.interfaces.config.IDhApiConfigValue";
            if (Boolean.FALSE.equals(call(call(graphics, type, "renderingEnabled"), value, "getValue"))) return false;
            return !"DISABLED".equals(String.valueOf(call(call(graphics, type, "renderingMode"), value, "getValue")));
        } catch (Throwable t) {
            return true;
        }
    }

    private static Object call(Object on, String as, String method) throws ReflectiveOperationException {
        return Class.forName(as).getMethod(method).invoke(on);
    }

    private static boolean iris() {
        try {
            if (iris == null) {
                Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                iris = api.getMethod("getInstance").invoke(null);
                inUse = api.getMethod("isShaderPackInUse");
            }
            return (boolean) inUse.invoke(iris);
        } catch (Throwable t) {
            return false;
        }
    }
}
