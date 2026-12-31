package ee.vance.antimatter.boot.scanfix;

/** Test fixture. */
public final class Helper {
    static long sum;

    static void add(int v) {
        sum += v;
    }

    static Object models() {
        return net.minecraft.client.Minecraft.getInstance().getModelManager();
    }
}
