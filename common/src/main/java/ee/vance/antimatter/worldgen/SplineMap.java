package ee.vance.antimatter.worldgen;

import com.google.common.collect.ImmutableList;
import net.minecraft.util.CubicSpline;
import net.minecraft.util.ToFloatFunction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

/** Copy only changed point lists on unpatched Minecraft splines. Calls the visitor even for repeated input nodes. */
public final class SplineMap {
    private static final Class<?> SINGLE = ImmutableList.of(0).getClass();
    private static final Class<?> MANY = ImmutableList.of(0, 1).getClass();
    private static final Class<?> MAPPED = Stream.of(0).toList().getClass();

    private SplineMap() {}

    @FunctionalInterface
    public interface Factory<C, I extends ToFloatFunction<C>> {
        CubicSpline<C, I> create(I coordinate, float[] positions, List<CubicSpline<C, I>> values, float[] derivatives);
    }

    private static boolean known(List<?> values) {
        Class<?> type = values.getClass();
        return type == SINGLE || type == MANY || type == MAPPED;
    }

    public static <C, I extends ToFloatFunction<C>> CubicSpline<C, I> map(
            CubicSpline<C, I> node, CubicSpline.CoordinateVisitor<I> visitor, Factory<C, I> factory) {
        if (!(node instanceof CubicSpline.Multipoint<C, I> point)) return node.mapAll(visitor);
        var input = point.values();
        // Builder values and the results of vanilla mappings are immutable. Unknown lists can
        // change during a callback or have a custom stream. Leave the entire operation to them.
        if (!known(input)) return node.mapAll(visitor);

        I coordinate = visitor.visit(point.coordinate());
        ArrayList<CubicSpline<C, I>> changed = null;
        for (int i = 0, n = input.size(); i < n; ++i) {
            var child = input.get(i);
            var result = map(child, visitor, factory);
            if (changed == null && result != child) {
                changed = new ArrayList<>(n);
                for (int j = 0; j < i; ++j) changed.add(input.get(j));
            }
            if (changed != null) changed.add(result);
        }
        // Preserve distinct parent nodes, bounds calculation and both original arrays.
        return factory.create(coordinate, point.locations(),
                changed == null ? input : Collections.unmodifiableList(changed), point.derivatives());
    }
}
