package ee.vance.antimatter.worldgen;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.SurfaceRules;

import javax.annotation.Nullable;
import java.util.List;

/**
 * The surface rule sequence walk for SurfaceSequenceLeanMixin. A subclass of SurfaceRules only so its code may name
 * the protected rule interface; never instantiated.
 */
public final class LeanSurface extends SurfaceRules {
    private LeanSurface() {
    }

    /** Vanilla's sequence: the first rule that gives a state, in list order. By index (the list is immutable). */
    @Nullable
    public static BlockState byIndex(List<?> rules, int x, int y, int z) {
        for (int i = 0, n = rules.size(); i < n; i++) {
            BlockState s = ((SurfaceRules.SurfaceRule) rules.get(i)).tryApply(x, y, z);
            if (s != null) {
                return s;
            }
        }
        return null;
    }

    /** Vanilla's loop as written (an iterator), for when the fast path is off. */
    @Nullable
    public static BlockState vanilla(List<?> rules, int x, int y, int z) {
        for (Object r : rules) {
            BlockState s = ((SurfaceRules.SurfaceRule) r).tryApply(x, y, z);
            if (s != null) {
                return s;
            }
        }
        return null;
    }
}
