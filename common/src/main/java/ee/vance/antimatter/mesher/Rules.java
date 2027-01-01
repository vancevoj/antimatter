package ee.vance.antimatter.mesher;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;

import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentHashMap;

/** Which blocks have rules of their own, found out from their classes: a block that keeps the common rule can be answered without asking it. */
final class Rules {
    private static final ConcurrentHashMap<String, Boolean> KNOWN = new ConcurrentHashMap<String, Boolean>();
    // names differ between editions, so the common methods are found by their shape
    private static final Method SIDE = find(boolean.class, IBlockState.class, IBlockAccess.class, BlockPos.class, EnumFacing.class), LIGHT = find(int.class, IBlockState.class, IBlockAccess.class, BlockPos.class), ACTUAL = find(IBlockState.class, IBlockState.class, IBlockAccess.class, BlockPos.class);

    private Rules() {
    }

    private static Method find(Class<?> result, Class<?>... of) {
        Method hit = null;
        for (Method m : Block.class.getDeclaredMethods()) if (m.getReturnType() == result && !java.lang.reflect.Modifier.isStatic(m.getModifiers()) && java.util.Arrays.equals(m.getParameterTypes(), of)) {
            if (hit != null) return null; // two of the same shape: then every block is asked
            hit = m;
        }
        return hit;
    }

    static boolean own(Block b, String what) {
        String key = b.getClass().getName() + what;
        Boolean o = KNOWN.get(key);
        if (o == null) KNOWN.put(key, o = look(b.getClass(), what.equals("side") ? SIDE : what.equals("light") ? LIGHT : ACTUAL));
        return o;
    }

    private static boolean look(Class<?> c, Method m) {
        if (m == null) return true;
        try {
            for (; c != Block.class; c = c.getSuperclass()) for (Method x : c.getDeclaredMethods()) if (x.getName().equals(m.getName()) && java.util.Arrays.equals(x.getParameterTypes(), m.getParameterTypes())) return true;
            return false;
        } catch (LinkageError unknown) {
            return true;
        }
    }
}
