/** Build tool: the classes this version's Shape changes. */
public final class ShapeList {
    public static void main(String[] a) throws Exception {
        var f = Class.forName("ee.vance.antimatter.install.Shape").getDeclaredField("CLASSES");
        f.setAccessible(true);
        for (Object c : new java.util.TreeSet<Object>((java.util.Set<?>) f.get(null))) System.out.println(c);
    }
}
