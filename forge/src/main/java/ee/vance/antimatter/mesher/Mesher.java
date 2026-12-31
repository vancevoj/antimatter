package ee.vance.antimatter.mesher;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.renderer.chunk.SetVisibility;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;

import java.util.concurrent.atomic.AtomicInteger;

/** Replace only the graph local to a section rebuild. Compare sampled results before publishing them. */
public final class Mesher extends VisGraph {
    private static final ThreadLocal<Mesher> SPARE = new ThreadLocal<Mesher>();
    private static final int EVERY = Config.number("mesher.verify"), FIRST = Config.number("mesher.verifyFirst");
    private static final AtomicInteger BUILT = new AtomicInteger(), COMPARED = new AtomicInteger();
    private final Flood flood = new Flood();
    private VisGraph check;

    private Mesher() {}

    public static VisGraph begin() {
        if (!Feature.MESHER.on()) return new VisGraph();
        Mesher graph = SPARE.get();
        if (graph == null) graph = new Mesher();
        else SPARE.remove();
        graph.flood.clear();
        int i = BUILT.incrementAndGet();
        graph.check = i <= FIRST || (EVERY > 0 && i % EVERY == 0) ? new VisGraph() : null;
        return graph;
    }

    @Override public void func_178606_a(BlockPos pos) {
        flood.solid(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
        if (check != null) check.func_178606_a(pos);
    }

    @Override public SetVisibility computeVisibility() {
        SetVisibility made = flood.result();
        if (check != null) {
            SetVisibility original = check.computeVisibility();
            check = null;
            COMPARED.incrementAndGet();
            for (EnumFacing a : EnumFacing.values()) for (EnumFacing b : EnumFacing.values()) {
                if (made.isVisible(a, b) != original.isVisible(a, b)) {
                    Guard.fail(Feature.MESHER, "section visibility " + a + " to " + b, null);
                    return original;
                }
            }
        }
        SPARE.set(this);
        return made;
    }

    public static String stats() { return "visibility graphs " + BUILT + ", compared " + COMPARED; }
}
